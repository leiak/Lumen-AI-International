package com.lumen.integration;

import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.OutboxStatus;
import com.lumen.tracking.dto.TrackingDtos;
import com.lumen.tracking.service.EtaService;
import com.lumen.tracking.service.ExceptionService;
import com.lumen.tracking.service.TrackingIngestService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** 4.15-T9: 跟踪全链路事件经真实 outbox 派发，无死信、不改委托单状态. */
@DisplayName("TrackingOutbox IT")
@TestPropertySource(properties = "lumen.outbox.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class TrackingOutboxIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final long ORDER_ID = 1L;
    private static final String REQUEST_ID = "REQ-4.15-OUTBOX-" + UUID.randomUUID();

    private static final List<String> TRACKING_EVENT_TYPES = List.of(
            "tracking.normalized", "tracking.published", "tracking.discarded",
            "tracking.milestone_reached", "tracking.exception_created",
            "tracking.exception_assigned", "tracking.exception_escalated",
            "tracking.exception_ticketed", "tracking.exception_resolved",
            "tracking.exception_closed", "tracking.exception_reopened",
            "eta.generated", "eta.updated", "eta.stale", "eta.confirmed");

    @Autowired private JdbcTemplate jdbc;
    @Autowired private TrackingIngestService ingestService;
    @Autowired private EtaService etaService;
    @Autowired private ExceptionService exceptionService;

    @BeforeEach
    void setUp() {
        TenantContext.set(TENANT);
        cleanOutbox();
    }

    @AfterEach
    void clean() {
        cleanOutbox();
        TenantContext.clear();
    }

    @Test
    @DisplayName("ingest→milestone→eta→exception→assign→escalate：outbox 全 DONE 且无死信")
    void trackingEvents_dispatchWithoutDeadLetter() {
        TrackingDtos.EventView event = ingestService.ingest(TENANT, new TrackingDtos.IngestRequest(
                REQUEST_ID, "EDI", "SRC-4.15", ORDER_ID, null, "MSKU4.15",
                "SHIPPED", LocalDateTime.now().minusMinutes(10), "已装船", "{}"));
        assertThat(event.pipelineStatus()).isEqualTo("PUBLISHED");

        etaService.generate(TENANT, new TrackingDtos.EtaRequest(
                "ORDER", ORDER_ID, "ARRIVAL", LocalDateTime.now().plusDays(3),
                new BigDecimal("0.8"), "v1"));

        TrackingDtos.ExceptionView exception = exceptionService.create(TENANT,
                new TrackingDtos.ExceptionCreateRequest(ORDER_ID, event.id(), "DELAY",
                        "MEDIUM", "延误", LocalDateTime.now().minusHours(1), "承运人"));
        exceptionService.assign(TENANT, exception.id(), 8L);
        exceptionService.escalate(TENANT, exception.id(), "SLA_TIMEOUT");

        awaitOutboxDone();

        Integer converted = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_order WHERE source_type='TRACKING' AND source_id=?",
                Integer.class, ORDER_ID);
        assertThat(converted).isZero();
    }

    private void awaitOutboxDone() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        String placeholders = String.join(",", TRACKING_EVENT_TYPES.stream().map(t -> "?").toList());
        while (System.nanoTime() < deadline) {
            List<String> statuses = jdbc.queryForList(
                    "SELECT status FROM t_event_outbox WHERE event_type IN (" + placeholders + ")",
                    String.class, TRACKING_EVENT_TYPES.toArray());
            if (statuses.size() >= 7 && statuses.stream().allMatch(s ->
                    OutboxStatus.DONE.name().equals(s) || OutboxStatus.DEAD_LETTER.name().equals(s))) {
                assertThat(statuses).as("跟踪域事件不能进死信")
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
        throw new AssertionError("跟踪事件 outbox 30s 内未派发完成");
    }

    private void cleanOutbox() {
        String placeholders = String.join(",", TRACKING_EVENT_TYPES.stream().map(t -> "?").toList());
        jdbc.update("DELETE FROM t_event_outbox WHERE event_type IN (" + placeholders + ")",
                TRACKING_EVENT_TYPES.toArray());
        jdbc.update("DELETE FROM t_milestone_instance WHERE order_id=?", ORDER_ID);
        jdbc.update("DELETE FROM t_exception_event WHERE order_id=?", ORDER_ID);
        jdbc.update("DELETE FROM t_eta WHERE related_biz_type='ORDER' AND related_biz_id=?", ORDER_ID);
        jdbc.update("DELETE FROM t_tracking_event WHERE order_id=?", ORDER_ID);
    }
}
