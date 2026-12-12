package com.lumen.integration;

import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.OutboxStatus;
import com.lumen.handling.dto.HandlingDtos;
import com.lumen.handling.service.HandlingOrderService;
import com.lumen.handling.service.HandlingResourceService;
import com.lumen.handling.service.TransshipmentService;
import com.lumen.segment.dto.SegmentDtos;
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

/** 4.18-T7: 装卸转运全链路事件经真实 outbox 派发，无死信、不改委托单与段. */
@DisplayName("HandlingOutbox IT")
@TestPropertySource(properties = "lumen.outbox.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class HandlingOutboxIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final long ORDER_ID = 2L;
    private static final String SUFFIX = UUID.randomUUID().toString().substring(0, 8);

    private static final List<String> HANDLING_EVENT_TYPES = List.of(
            "ts.arrived", "ts.loading", "ts.transferred", "ts.departed", "ts.exception",
            "hd.started", "hd.completed", "hd.exc",
            "resource.occupied", "resource.released");

    @Autowired private JdbcTemplate jdbc;
    @Autowired private SegmentService segmentService;
    @Autowired private TransshipmentService transshipmentService;
    @Autowired private HandlingResourceService resourceService;
    @Autowired private HandlingOrderService orderService;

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
                ORDER_ID, "ORD-HANDLING-IT-" + SUFFIX);
    }

    @AfterEach
    void tearDown() {
        clean();
        TenantContext.clear();
    }

    @Test
    @DisplayName("创建段→转运任务→资源占用→装卸→换装完成→离场→释放：outbox 全 DONE 无死信，不改委托单/段")
    void handlingEvents_dispatchWithoutDeadLetter() {
        String orderStatusBefore = anyStatus("SELECT order_status FROM t_order WHERE id=?", ORDER_ID);

        // 用段服务建两个段（4.17 能力）
        SegmentDtos.View seg1 = segmentService.create(TENANT, new SegmentDtos.CreateRequest(
                ORDER_ID, 1, "TRUCK", 11L, 12L, 21L,
                LocalDate.of(2026, 12, 12), LocalDate.of(2026, 12, 12), "REQ-S1-" + SUFFIX, "段1"));
        SegmentDtos.View seg2 = segmentService.create(TENANT, new SegmentDtos.CreateRequest(
                ORDER_ID, 2, "RAIL", 12L, 13L, 22L,
                LocalDate.of(2026, 12, 13), LocalDate.of(2026, 12, 14), "REQ-S2-" + SUFFIX, "段2"));

        // 转运任务（DIRECT 模式）
        HandlingDtos.TaskView task = transshipmentService.create(TENANT,
                new HandlingDtos.CreateTaskRequest(ORDER_ID, seg1.id(), seg2.id(), 2L, "DIRECT",
                        LocalDateTime.now(), "REQ-TASK-" + SUFFIX, "换装任务"));
        assertThat(task.tsStatus()).isEqualTo("PENDING");

        // 资源占用 → 作业派工/完成 → 释放
        HandlingDtos.ResourceView occupied = resourceService.occupy(TENANT,
                new HandlingDtos.OccupyRequest(1L, task.taskNo(), "REQ-OCC-" + SUFFIX));
        assertThat(occupied.resStatus()).isEqualTo("OCCUPIED");
        HandlingDtos.OrderView ho = orderService.create(TENANT,
                new HandlingDtos.CreateOrderRequest(task.id(), "BOTH", 1L, 99L, "作业"));
        orderService.start(TENANT, ho.id());
        orderService.complete(TENANT, ho.id());
        resourceService.release(TENANT, 1L, "REQ-REL-" + SUFFIX);

        // 转运任务推进到换装完成、离场
        transshipmentService.advance(TENANT, task.id(),
                new HandlingDtos.AdvanceRequest("arrive", "arrived", null));
        transshipmentService.advance(TENANT, task.id(),
                new HandlingDtos.AdvanceRequest("load", "loading", null));
        transshipmentService.advance(TENANT, task.id(),
                new HandlingDtos.AdvanceRequest("transfer", "transferred", "DOC-" + SUFFIX));
        transshipmentService.advance(TENANT, task.id(),
                new HandlingDtos.AdvanceRequest("depart", "departed", null));

        awaitOutboxDone();

        assertThat(anyStatus("SELECT order_status FROM t_order WHERE id=?", ORDER_ID)).isEqualTo(orderStatusBefore);
        String segStatus = anyStatus("SELECT segment_status FROM t_order_segment WHERE id=?", seg1.id());
        assertThat(segStatus).isEqualTo("PENDING");
    }

    private void awaitOutboxDone() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        String placeholders = String.join(",", HANDLING_EVENT_TYPES.stream().map(t -> "?").toList());
        while (System.nanoTime() < deadline) {
            List<String> statuses = jdbc.queryForList(
                    "SELECT status FROM t_event_outbox WHERE event_type IN (" + placeholders + ")",
                    String.class, HANDLING_EVENT_TYPES.toArray());
            if (statuses.size() >= 8 && statuses.stream().allMatch(s ->
                    OutboxStatus.DONE.name().equals(s) || OutboxStatus.DEAD_LETTER.name().equals(s))) {
                assertThat(statuses).as("装卸转运域事件不能进死信")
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
        throw new AssertionError("装卸转运事件 outbox 30s 内未派发完成");
    }

    private String anyStatus(String sql, Object... args) {
        List<String> rows = jdbc.queryForList(sql, String.class, args);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private void clean() {
        String placeholders = String.join(",", HANDLING_EVENT_TYPES.stream().map(t -> "?").toList());
        jdbc.update("DELETE FROM t_event_outbox WHERE event_type IN (" + placeholders + ")",
                HANDLING_EVENT_TYPES.toArray());
        jdbc.update("DELETE FROM t_handling_order WHERE transshipment_task_id IN "
                + "(SELECT id FROM t_transshipment_task WHERE order_id=?)", ORDER_ID);
        jdbc.update("DELETE FROM t_transshipment_task WHERE order_id=?", ORDER_ID);
        jdbc.update("UPDATE t_handling_resource SET res_status='IDLE', occupied_by=NULL WHERE id IN (1,2)");
        jdbc.update("DELETE FROM t_order_segment WHERE order_id=?", ORDER_ID);
        jdbc.update("DELETE FROM t_order WHERE id=?", ORDER_ID);
    }
}
