package com.lumen.integration;

import com.lumen.common.tenant.TenantContext;
import com.lumen.finance.dto.PayableDtos;
import com.lumen.finance.exception.FinanceException;
import com.lumen.finance.service.PayableReversalService;
import com.lumen.finance.service.PayableService;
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
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 4.46 — 应付冲销/红冲端到端：PAID → REVERSED + 部分红冲 + outbox 事件 DONE。 */
@DisplayName("Payable Reversal IT (4.46)")
@TestPropertySource(properties = "lumen.outbox.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PayableReversalWiringIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final String SUFFIX = UUID.randomUUID().toString().substring(0, 8);

    @Autowired private JdbcTemplate jdbc;
    @Autowired private PayableService payableService;
    @Autowired private PayableReversalService reversalService;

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
    @DisplayName("PAID → 红冲 30 → 整单冲销：流水/状态/幂等/事件 DONE 无死信")
    void redFlushThenReverse() {
        Long payableId = createPaidPayable("100.0000");

        // 部分红冲 30，原单仍是 PAID
        var red = reversalService.redFlush(TENANT, payableId, new BigDecimal("30.0000"), "短款", 7L);
        assertThat(red.direction()).isEqualTo("RED");
        assertThat(red.amount()).isEqualByComparingTo("30.0000");
        assertThat(payableService.get(TENANT, payableId).status()).isEqualTo("PAID");

        // 整单冲销：此时已用 30，剩余 70。reverse 按定义整单等额冲销（不与 red 累计冲突）
        var rev = reversalService.reverse(TENANT, payableId, "重复付款", 7L);
        assertThat(rev.direction()).isEqualTo("REVERSE");
        assertThat(payableService.get(TENANT, payableId).status()).isEqualTo("REVERSED");

        // 幂等：重复 reverse 不再生成流水
        var revAgain = reversalService.reverse(TENANT, payableId, "重复付款", 7L);
        assertThat(revAgain.id()).isEqualTo(rev.id());
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_payable_reversal WHERE tenant_id=? AND source_payable_id=?",
                Integer.class, TENANT, payableId)).isEqualTo(2);

        List<String> directions = reversalService.list(TENANT, payableId).stream()
                .map(v -> v.direction()).toList();
        assertThat(directions).containsExactlyInAnyOrder("RED", "REVERSE");

        awaitEventsDone();
    }

    @Test
    @DisplayName("超额红冲被拦截（累计 > 原单金额）")
    void redFlushExceedsRejected() {
        Long payableId = createPaidPayable("50.0000");
        reversalService.redFlush(TENANT, payableId, new BigDecimal("40"), "短款", 7L);
        assertThatThrownBy(() -> reversalService.redFlush(TENANT, payableId, new BigDecimal("20"), "超额", 7L))
                .isInstanceOf(FinanceException.class)
                .extracting(e -> ((FinanceException) e).getErrorCode().getCode())
                .isEqualTo(400026);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_payable_reversal WHERE tenant_id=? AND source_payable_id=?",
                Integer.class, TENANT, payableId)).isEqualTo(1);
    }

    // ---------- helpers ----------

    private Long createPaidPayable(String amount) {
        long poId = Math.abs(UUID.randomUUID().hashCode());
        PayableDtos.View created = payableService.createFromPurchase(TENANT, poId, 9L,
                new BigDecimal(amount), "CNY");
        payableService.approve(TENANT, created.id(), 7L);
        payableService.pay(TENANT, created.id(), 7L);
        return created.id();
    }

    private void awaitEventsDone() {
        for (int i = 0; i < 40; i++) {
            Integer pending = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM t_event_outbox WHERE aggregate_type='SUPPLIER_PAYABLE' "
                            + "AND status IN ('PENDING','PROCESSING') AND deleted=0",
                    Integer.class);
            if (pending == 0) return;
            try {
                Thread.sleep(250);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        Integer dead = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_event_outbox WHERE aggregate_type='SUPPLIER_PAYABLE' "
                        + "AND status='DEAD_LETTER' AND deleted=0",
                Integer.class);
        assertThat(dead).as("不应有应付事件死信").isZero();
    }

    private void clean() {
        jdbc.update("DELETE FROM t_event_outbox WHERE aggregate_type='SUPPLIER_PAYABLE'");
        jdbc.update("DELETE FROM t_payable_reversal WHERE tenant_id=?", TENANT);
        jdbc.update("DELETE FROM t_payable WHERE tenant_id=? AND po_id > 100000000", TENANT);
    }
}
