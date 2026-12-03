package com.lumen.integration;

import com.lumen.common.tenant.TenantContext;
import com.lumen.quotation.event.QuotationEvent;
import com.lumen.quotation.listener.QuotationAcceptedListener;
import com.lumen.quotation.service.QuotationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 4.13-L3 —— 授信初评在真实库上的占用 / 不足 / 固化. */
@DisplayName("CustomerCredit IT")
@TestPropertySource(properties = "quotation.credit.check-enabled=true")
class CustomerCreditIT extends IntegrationBase {

    private static final long QUOTATION_ID = 993_001L;
    private static final long CUSTOMER_ID = 993_011L;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private QuotationService quotationService;
    @Autowired private QuotationAcceptedListener listener;

    @BeforeEach
    void setUp() {
        // MP 租户拦截器按 TenantContext 过滤；显式固定为种子数据的 tenant=1
        TenantContext.set(1L);
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM t_order_service_item WHERE order_id IN "
            + "(SELECT id FROM t_order WHERE source_type='QUOTATION' AND source_id=?)", QUOTATION_ID);
        jdbc.update("DELETE FROM t_order_cargo WHERE order_id IN "
            + "(SELECT id FROM t_order WHERE source_type='QUOTATION' AND source_id=?)", QUOTATION_ID);
        jdbc.update("DELETE FROM t_order WHERE source_type='QUOTATION' AND source_id=?", QUOTATION_ID);
        jdbc.update("DELETE FROM t_quotation_item WHERE quotation_id=?", QUOTATION_ID);
        jdbc.update("DELETE FROM t_quotation WHERE id=?", QUOTATION_ID);
        jdbc.update("DELETE FROM t_customer_credit WHERE customer_id=?", CUSTOMER_ID);
        TenantContext.clear();
    }

    @Test
    @DisplayName("send: 占用额度并写 credit_hold_amount")
    void send_holdsCredit() {
        seedCredit("1000");
        seedQuotation("APPROVED", "0");

        quotationService.send(1L, QUOTATION_ID);

        assertThat(hold()).isEqualByComparingTo("100.00");
        assertThat(jdbc.queryForObject(
            "SELECT credit_hold_amount FROM t_quotation WHERE id=?", BigDecimal.class, QUOTATION_ID))
            .isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("send: 可用额度不足 ⇒ 422，不发送不占用")
    void send_creditInsufficient() {
        seedCredit("50");
        seedQuotation("APPROVED", "0");

        assertThatThrownBy(() -> quotationService.send(1L, QUOTATION_ID))
            .isInstanceOf(com.lumen.quotation.QuotationException.class);

        assertThat(hold()).isEqualByComparingTo("0.00");
        assertThat(jdbc.queryForObject(
            "SELECT quotation_status FROM t_quotation WHERE id=?", String.class, QUOTATION_ID))
            .isEqualTo("APPROVED");
    }

    @Test
    @DisplayName("转委托: 占用固化为已用额度")
    void conversion_capturesHold() {
        seedCredit("1000");
        jdbc.update("UPDATE t_customer_credit SET credit_hold=100 WHERE customer_id=?", CUSTOMER_ID);
        seedQuotation("ACCEPTED", "100");
        jdbc.update("INSERT INTO t_quotation_item (id, tenant_id, quotation_id, fee_type, fee_name, "
                + "fee_category, calc_basis, qty, unit_price, amount, currency_code, created_at, "
                + "updated_at, version, deleted) VALUES (?, 1, ?, 'OCEAN_FREIGHT', '海运费', "
                + "'BASE', 'TICKET', 1, 100, 100.00, 'USD', NOW(), NOW(), 0, 0)",
            993_021L, QUOTATION_ID);

        listener.onAccepted(new QuotationEvent.Accepted(1L, QUOTATION_ID, null, CUSTOMER_ID, null));

        assertThat(hold()).isEqualByComparingTo("0.00");
        assertThat(jdbc.queryForObject(
            "SELECT credit_used FROM t_customer_credit WHERE customer_id=?", BigDecimal.class, CUSTOMER_ID))
            .isEqualByComparingTo("100.00");
    }

    private BigDecimal hold() {
        return jdbc.queryForObject(
            "SELECT credit_hold FROM t_customer_credit WHERE customer_id=?", BigDecimal.class, CUSTOMER_ID);
    }

    private void seedCredit(String limit) {
        jdbc.update("INSERT INTO t_customer_credit (id, tenant_id, customer_id, credit_limit, "
                + "credit_used, credit_hold, currency_code, created_at, updated_at, version, deleted) "
                + "VALUES (?, 1, ?, ?, 0, 0, 'USD', NOW(), NOW(), 0, 0)",
            993_031L, CUSTOMER_ID, new BigDecimal(limit));
    }

    private void seedQuotation(String status, String held) {
        jdbc.update("INSERT INTO t_quotation (id, tenant_id, quotation_no, customer_id, type, "
                + "origin_port, dest_port, trade_direction, incoterms, service_type, "
                + "quotation_status, approval_status, total_amount, subtotal_amount, discount_amount, "
                + "gross_profit, gross_margin_pct, cost_total, currency_code, valid_days, "
                + "fx_from, fx_to, credit_hold_amount, created_at, updated_at, version, deleted) "
                + "VALUES (?, 1, ?, ?, 'SEA', 'SHA', 'LAX', 'EXPORT', 'FOB', 'P2P', ?, 'APPROVED', "
                + "100.00, 100.00, 0, 20.00, 0.2000, 80.00, 'USD', 7, 'USD', 'USD', ?, NOW(), NOW(), 0, 0)",
            QUOTATION_ID, "QT-4.13-CREDIT-" + QUOTATION_ID, CUSTOMER_ID, status, new BigDecimal(held));
    }
}
