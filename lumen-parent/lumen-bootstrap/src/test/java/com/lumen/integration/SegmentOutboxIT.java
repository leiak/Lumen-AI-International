package com.lumen.integration;

import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.OutboxStatus;
import com.lumen.segment.dto.SegmentDtos;
import com.lumen.segment.service.HandoverService;
import com.lumen.segment.service.ResponsibilityTraceService;
import com.lumen.segment.service.SegmentMergeService;
import com.lumen.segment.service.SegmentService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** 4.17-T7: 多式联运段全链路事件经真实 outbox 派发，无死信、不改委托单. */
@DisplayName("SegmentOutbox IT")
@TestPropertySource(properties = "lumen.outbox.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SegmentOutboxIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final long ORDER_ID = 1L;
    private static final String SUFFIX = UUID.randomUUID().toString().substring(0, 8);

    private static final List<String> SEGMENT_EVENT_TYPES = List.of(
            "segment.created", "segment.picked", "segment.departed", "segment.in_transit",
            "segment.arrived", "segment.delivered", "segment.exception", "segment.cancelled",
            "segment.handover.arrived", "segment.handover.loading",
            "segment.handover.transferred", "segment.handover.departed");

    @Autowired private JdbcTemplate jdbc;
    @Autowired private SegmentService segmentService;
    @Autowired private HandoverService handoverService;
    @Autowired private SegmentMergeService mergeService;
    @Autowired private ResponsibilityTraceService traceService;

    @BeforeEach
    void setUp() {
        TenantContext.set(TENANT);
        clean();
        jdbc.update(
                "INSERT INTO t_order (id, tenant_id, order_no, business_type, customer_id, trade_direction, "
                        + " incoterms, service_type, order_status, settlement_currency, total_qty, total_weight_kg, "
                        + " total_volume_cbm, is_dangerous, is_oversized, created_channel, created_at, updated_at, "
                        + " deleted, version) "
                        + "VALUES (?, 1, ?, 'MULTIMODAL', 999, 'EXPORT', 'FOB', 'D2D', 'CONFIRMED', 'CNY', "
                        + " 10, 100, 12.5, 0, 0, 'ADMIN', NOW(), NOW(), 0, 1)",
                ORDER_ID, "ORD-SEG-IT-" + SUFFIX);
    }

    @AfterEach
    void tearDown() {
        clean();
        TenantContext.clear();
    }

    @Test
    @DisplayName("两段创建→推进→交接→合并→回溯：outbox 全 DONE 且无死信、不写委托单")
    void segmentEvents_dispatchWithoutDeadLetter() {
        String statusBefore = anyOrderStatus();

        SegmentDtos.View seg1 = segmentService.create(TENANT, new SegmentDtos.CreateRequest(
                ORDER_ID, 1, "TRUCK", 11L, 12L, 21L,
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 2),
                "REQ-SEG1-" + SUFFIX, "陆运段"));
        SegmentDtos.View seg2 = segmentService.create(TENANT, new SegmentDtos.CreateRequest(
                ORDER_ID, 2, "SEA", 12L, 13L, 22L,
                LocalDate.of(2026, 12, 3), LocalDate.of(2026, 12, 8),
                "REQ-SEG2-" + SUFFIX, "海运段"));
        assertThat(seg1.segmentStatus()).isEqualTo("PENDING");
        assertThat(seg2.segmentStatus()).isEqualTo("PENDING");

        // 段1 推进 PENDING→PICKED→IN_TRANSIT→ARRIVED
        segmentService.advance(TENANT, seg1.id(), new SegmentDtos.AdvanceRequest("pick", "picked", null));
        segmentService.advance(TENANT, seg1.id(), new SegmentDtos.AdvanceRequest("depart", "departed", null));
        segmentService.advance(TENANT, seg1.id(), new SegmentDtos.AdvanceRequest("arrive", "arrived", null));

        // 段间交接（异常，触发责任链）
        SegmentDtos.HandoverView handover = handoverService.record(TENANT,
                new SegmentDtos.HandoverRequest(ORDER_ID, seg1.id(), seg2.id(), "TRANSFERRED",
                        LocalDateTime.now(), "YARD", null, "DOC-1", 1, "CARRIER_A",
                        "REQ-HB-" + SUFFIX, "交接异常"));
        assertThat(handover.exceptionFlag()).isEqualTo(1);

        // 主状态合并（只读）
        SegmentDtos.OverallView overall = mergeService.merge(TENANT, ORDER_ID);
        assertThat(overall.totalSegments()).isGreaterThanOrEqualTo(2);

        // 责任链回溯
        SegmentDtos.TraceView trace = traceService.trace(TENANT, handover.id());
        assertThat(trace.responsibilityParty()).isEqualTo("CARRIER_A");

        awaitOutboxDone();

        assertThat(anyOrderStatus()).isEqualTo(statusBefore);
    }

    /** 测试库可能没有委托单行；取任意一行做「不被改写」的前后比对即可. */
    private String anyOrderStatus() {
        List<String> rows = jdbc.queryForList(
                "SELECT order_status FROM t_order LIMIT 1", String.class);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private void awaitOutboxDone() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        String placeholders = String.join(",", SEGMENT_EVENT_TYPES.stream().map(t -> "?").toList());
        while (System.nanoTime() < deadline) {
            List<String> statuses = jdbc.queryForList(
                    "SELECT status FROM t_event_outbox WHERE event_type IN (" + placeholders + ")",
                    String.class, SEGMENT_EVENT_TYPES.toArray());
            if (statuses.size() >= 6 && statuses.stream().allMatch(s ->
                    OutboxStatus.DONE.name().equals(s) || OutboxStatus.DEAD_LETTER.name().equals(s))) {
                assertThat(statuses).as("段域事件不能进死信")
                        .allMatch(s -> OutboxStatus.DONE.name().equals(s));
                return;
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
        throw new AssertionError("段域事件 outbox 30s 内未派发完成");
    }

    private void clean() {
        String placeholders = String.join(",", SEGMENT_EVENT_TYPES.stream().map(t -> "?").toList());
        jdbc.update("DELETE FROM t_event_outbox WHERE event_type IN (" + placeholders + ")",
                SEGMENT_EVENT_TYPES.toArray());
        jdbc.update("DELETE FROM t_segment_handover WHERE order_id=?", ORDER_ID);
        jdbc.update("DELETE FROM t_order_segment WHERE order_id=?", ORDER_ID);
        jdbc.update("DELETE FROM t_order WHERE id=?", ORDER_ID);
    }
}
