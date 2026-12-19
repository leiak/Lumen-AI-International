package com.lumen.integration;

import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.OutboxStatus;
import com.lumen.procurement.service.DemandSuggestionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** 4.47 — 需求建议事件 → outbox → listener → 采购申请 DRAFT 端到端。 */
@DisplayName("DemandSuggestion IT (4.47)")
@TestPropertySource(properties = "lumen.outbox.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class DemandSuggestionIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final String SUFFIX = UUID.randomUUID().toString().substring(0, 8);

    @Autowired private JdbcTemplate jdbc;
    @Autowired private DemandSuggestionService suggestionService;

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
    @DisplayName("suggest → pu.demandSuggested DONE → 采购申请 DRAFT，重复投递幂等")
    void suggest_createsDraftRequestIdempotently() {
        String source = "FORECAST-" + SUFFIX;
        var view = suggestionService.suggest(TENANT, "SKU-47-" + SUFFIX, new BigDecimal("5"),
                new BigDecimal("20.5"), "CNY", source, 7L);

        awaitOutboxDone();
        Integer dead = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_event_outbox WHERE event_type='pu.demandSuggested' "
                        + "AND status='DEAD_LETTER' AND deleted=0", Integer.class);
        assertThat(dead).isZero();

        var row = jdbc.queryForMap(
                "SELECT request_id, req_type, request_status, budget_amount FROM t_purchase_request "
                        + "WHERE tenant_id=? AND request_id=?", TENANT, view.requestId());
        assertThat(row.get("request_status")).isEqualTo("DRAFT");
        assertThat(row.get("req_type")).isEqualTo("MATERIAL");
        assertThat(row.get("request_id")).isEqualTo(view.requestId());
        Integer items = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_purchase_request_item WHERE tenant_id=? AND pr_id IN "
                        + "(SELECT id FROM t_purchase_request WHERE tenant_id=? AND request_id=?)",
                Integer.class, TENANT, TENANT, view.requestId());
        assertThat(items).isEqualTo(1);

        // 重复投递：listener 再收一次，采购申请不重复
        jdbc.update("DELETE FROM t_event_outbox WHERE event_type='pu.demandSuggested'");
        suggestionService.suggest(TENANT, "SKU-47-" + SUFFIX, new BigDecimal("5"),
                new BigDecimal("20.5"), "CNY", source, 7L);
        awaitOutboxDone();
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_purchase_request WHERE tenant_id=? AND request_id=?",
                Integer.class, TENANT, view.requestId());
        assertThat(count).isEqualTo(1);
    }

    private void awaitOutboxDone() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
        while (System.nanoTime() < deadline) {
            List<String> statuses = jdbc.queryForList(
                    "SELECT status FROM t_event_outbox WHERE event_type='pu.demandSuggested' AND deleted=0",
                    String.class);
            if (!statuses.isEmpty() && statuses.stream().allMatch(s ->
                    OutboxStatus.DONE.name().equals(s) || OutboxStatus.DEAD_LETTER.name().equals(s))) {
                return;
            }
            try {
                Thread.sleep(250);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    private void clean() {
        jdbc.update("DELETE FROM t_event_outbox WHERE event_type='pu.demandSuggested'");
        jdbc.update("DELETE FROM t_purchase_request_item WHERE tenant_id=? AND pr_id IN "
                + "(SELECT id FROM t_purchase_request WHERE tenant_id=? AND request_id LIKE 'DEMAND-%')",
                TENANT, TENANT);
        jdbc.update("DELETE FROM t_purchase_request WHERE tenant_id=? AND request_id LIKE 'DEMAND-%'",
                TENANT);
    }
}
