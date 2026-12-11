package com.lumen.integration;

import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.OutboxStatus;
import com.lumen.customs.dto.CustomsDtos;
import com.lumen.customs.service.CustomsDeclarationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** 4.16-T9: 报关全链路事件经真实 outbox 派发，无死信、不改委托单. */
@DisplayName("CustomsOutbox IT")
@TestPropertySource(properties = "lumen.outbox.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CustomsOutboxIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final long ORDER_ID = 1L;
    private static final String REQUEST_ID = "REQ-4.16-OUTBOX-" + UUID.randomUUID();

    private static final List<String> CUSTOMS_EVENT_TYPES = List.of(
            "customs.pre_submit", "customs.submitted", "customs.inspecting",
            "customs.released", "customs.rejected", "customs.inspection_exception",
            "customs.closed", "customs.cancelled", "customs.voided", "customs.returned");

    @Autowired private JdbcTemplate jdbc;
    @Autowired private CustomsDeclarationService service;

    @BeforeEach
    void setUp() {
        TenantContext.set(TENANT);
        clean();
    }

    @AfterEach
    void tearDown() {
        clean();
        TenantContext.clear();
    }

    @Test
    @DisplayName("create→preSubmit→submit→inspect→release→close：outbox 全 DONE 且无死信")
    void customsEvents_dispatchWithoutDeadLetter() {
        CustomsDtos.View created = service.create(TENANT, new CustomsDtos.CreateRequest(
                ORDER_ID, null, "BL-4.16", "EXPORT", "GENERAL", "SEA", "CN", "US",
                9L, 10L, 11L, new BigDecimal("1000.00"), "USD", new BigDecimal("7.1"),
                REQUEST_ID, "4.16 outbox",
                List.of(new CustomsDtos.ItemRequest(1, "8471", "电脑", "Computer", null, null,
                        null, new BigDecimal("2"), "台", new BigDecimal("500"), null,
                        "USD", "CN", null)),
                List.of(new CustomsDtos.DocumentRequest("INVOICE", "INV-4.16",
                        LocalDate.of(2026, 12, 1), 1L))));
        assertThat(created.declarationStatus()).isEqualTo("DRAFT");

        service.preSubmit(TENANT, created.id());
        service.submit(TENANT, created.id());
        service.inspect(TENANT, created.id(), "NORMAL");
        service.release(TENANT, created.id());
        service.close(TENANT, created.id());

        awaitOutboxDone();

        Integer converted = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_order WHERE source_type='CUSTOMS' AND source_id=?",
                Integer.class, ORDER_ID);
        assertThat(converted).isZero();
    }

    private void awaitOutboxDone() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        String placeholders = String.join(",", CUSTOMS_EVENT_TYPES.stream().map(t -> "?").toList());
        while (System.nanoTime() < deadline) {
            List<String> statuses = jdbc.queryForList(
                    "SELECT status FROM t_event_outbox WHERE event_type IN (" + placeholders + ")",
                    String.class, CUSTOMS_EVENT_TYPES.toArray());
            if (statuses.size() >= 5 && statuses.stream().allMatch(s ->
                    OutboxStatus.DONE.name().equals(s) || OutboxStatus.DEAD_LETTER.name().equals(s))) {
                assertThat(statuses).as("报关域事件不能进死信")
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
        throw new AssertionError("报关事件 outbox 30s 内未派发完成");
    }

    private void clean() {
        String placeholders = String.join(",", CUSTOMS_EVENT_TYPES.stream().map(t -> "?").toList());
        jdbc.update("DELETE FROM t_event_outbox WHERE event_type IN (" + placeholders + ")",
                CUSTOMS_EVENT_TYPES.toArray());
        jdbc.update("DELETE FROM t_customs_document WHERE declaration_id IN "
                + "(SELECT id FROM t_customs_declaration WHERE order_id=?)", ORDER_ID);
        jdbc.update("DELETE FROM t_customs_declaration_item WHERE declaration_id IN "
                + "(SELECT id FROM t_customs_declaration WHERE order_id=?)", ORDER_ID);
        jdbc.update("DELETE FROM t_customs_declaration WHERE order_id=?", ORDER_ID);
    }
}
