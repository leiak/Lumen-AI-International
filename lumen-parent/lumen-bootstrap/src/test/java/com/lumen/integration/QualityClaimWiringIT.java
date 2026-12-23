package com.lumen.integration;

import com.lumen.common.tenant.TenantContext;
import com.lumen.finance.service.PayableService;
import com.lumen.procurement.dto.QualityClaimDtos;
import com.lumen.procurement.service.QualityClaimService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 4.50 质量扣款端到端：质检差异 → 扣款单 → 审批 → 结算红冲应付 + outbox 事件 DONE. */
@DisplayName("QualityClaim Wiring IT (4.50)")
@TestPropertySource(properties = "lumen.outbox.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class QualityClaimWiringIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final long SUPPLIER = 9L;
    private static final String SUFFIX = UUID.randomUUID().toString().substring(0, 8);

    @Autowired private JdbcTemplate jdbc;
    @Autowired private PayableService payableService;
    @Autowired private QualityClaimService claimService;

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
    @DisplayName("全流程：create(幂等) → submit → approve → settle → 应付 RED 流水 + 事件 DONE")
    void fullLifecycle() {
        long poId = seedPoWithUnqualifiedLine();
        String sku = "SKU-QC-" + SUFFIX;
        long payableId = createPaidPayable(poId);

        // 扣款金额 = 10 * 10.0000 * 0.8 = 80.0000
        QualityClaimDtos.View created = claimService.create(TENANT, poId, sku,
                new BigDecimal("0.8"), "质检不合格", 42L);
        assertThat(created.claimAmount()).isEqualByComparingTo("80.0000");
        assertThat(created.payableId()).isEqualTo(payableId);
        assertThat(created.status()).isEqualTo("DRAFT");

        // 幂等
        QualityClaimDtos.View again = claimService.create(TENANT, poId, sku,
                new BigDecimal("0.8"), "质检不合格", 42L);
        assertThat(again.id()).isEqualTo(created.id());

        assertThat(claimService.submit(TENANT, created.id(), 42L).status()).isEqualTo("SUBMITTED");
        assertThat(claimService.approve(TENANT, created.id(), 42L).status()).isEqualTo("APPROVED");
        assertThat(claimService.settle(TENANT, created.id(), 42L).status()).isEqualTo("SETTLED");

        Integer redCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_payable_reversal WHERE tenant_id=? AND source_payable_id=? "
                        + "AND direction='RED' AND amount=80.0000", Integer.class, TENANT, payableId);
        assertThat(redCount).isEqualTo(1);
        assertThat(payableService.get(TENANT, payableId).status()).isEqualTo("PAID");
        awaitEventsDone();
    }

    @Test
    @DisplayName("应付未 PAID 时结算被拒，不生成红冲流水")
    void settleBeforePayablePaidRejected() {
        long poId = seedPoWithUnqualifiedLine();
        String sku = "SKU-QC-" + SUFFIX;
        long payableId = seedOpenPayable(poId);

        QualityClaimDtos.View created = claimService.create(TENANT, poId, sku,
                BigDecimal.ONE, "换货", 42L);
        assertThat(created.payableId()).isEqualTo(payableId);
        claimService.submit(TENANT, created.id(), 42L);
        claimService.approve(TENANT, created.id(), 42L);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> claimService.settle(TENANT, created.id(), 42L))
                .isInstanceOf(com.lumen.finance.exception.FinanceException.class);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_payable_reversal WHERE tenant_id=? AND source_payable_id=?",
                Integer.class, TENANT, payableId)).isZero();
    }

    // ==================== helpers ====================

    private long seedPoWithUnqualifiedLine() {
        long poId = 1_000_000_000L + Math.abs(UUID.randomUUID().hashCode());
        String poNo = "PO-QC-" + SUFFIX;
        String sku = "SKU-QC-" + SUFFIX;
        jdbc.update("INSERT INTO t_purchase_order (id,tenant_id,po_no,supplier_id,po_status,order_amount,currency_code,"
                        + "version,deleted) VALUES (?,1,?,?,'RECEIVED',100.0000,'CNY',1,0)",
                poId, poNo, SUPPLIER);
        jdbc.update("INSERT INTO t_purchase_order_item (id,tenant_id,po_id,sku,item_name,qty,unit_price,amount,"
                        + "received_qty,quality_status,version,deleted) VALUES (?,1,?,?,?,10.0000,10.0000,100.0000,"
                        + "10.0000,'UNQUALIFIED',1,0)",
                poId, poId, sku, "测试配件");
        return poId;
    }

    private long createPaidPayable(long poId) {
        var created = payableService.createFromPurchase(TENANT, poId, SUPPLIER,
                new BigDecimal("100.0000"), "CNY");
        payableService.approve(TENANT, created.id(), 7L);
        payableService.pay(TENANT, created.id(), 7L);
        return created.id();
    }

    private long seedOpenPayable(long poId) {
        var created = payableService.createFromPurchase(TENANT, poId, SUPPLIER,
                new BigDecimal("100.0000"), "CNY");
        return created.id();
    }

    private void awaitEventsDone() {
        for (int i = 0; i < 40; i++) {
            Integer pending = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM t_event_outbox WHERE aggregate_type='QUALITY_CLAIM' "
                            + "AND status IN ('PENDING','PROCESSING') AND deleted=0", Integer.class);
            if (pending == 0) return;
            try {
                Thread.sleep(250);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        Integer dead = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_event_outbox WHERE aggregate_type='QUALITY_CLAIM' "
                        + "AND status='DEAD_LETTER' AND deleted=0", Integer.class);
        assertThat(dead).as("不应有质量扣款事件死信").isZero();
    }

    private void clean() {
        jdbc.update("DELETE FROM t_event_outbox WHERE aggregate_type='QUALITY_CLAIM'");
        jdbc.update("DELETE FROM t_payable_reversal WHERE tenant_id=? AND source_payable_id IN "
                + "(SELECT id FROM t_payable WHERE tenant_id=? AND po_id > 100000000)", TENANT, TENANT);
        jdbc.update("DELETE FROM t_quality_claim WHERE tenant_id=? AND po_id > 100000000", TENANT);
        jdbc.update("DELETE FROM t_payable WHERE tenant_id=? AND po_id > 100000000", TENANT);
        jdbc.update("DELETE FROM t_purchase_order_item WHERE tenant_id=? AND po_id > 100000000", TENANT);
        jdbc.update("DELETE FROM t_purchase_order WHERE tenant_id=? AND id > 100000000", TENANT);
    }
}
