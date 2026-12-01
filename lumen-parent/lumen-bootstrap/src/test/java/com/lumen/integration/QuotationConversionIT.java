package com.lumen.integration;

import com.lumen.common.tenant.TenantContext;
import com.lumen.quotation.event.QuotationEvent;
import com.lumen.quotation.listener.QuotationAcceptedListener;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 4.13 Task 8 —— 报价采纳转委托的落库与幂等. */
@DisplayName("QuotationConversion IT")
class QuotationConversionIT extends IntegrationBase {

    private static final long QUOTATION_ID = 992_001L;
    private static final long CUSTOMER_ID = 992_011L;
    private static final long ITEM_ID = 992_021L;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private QuotationAcceptedListener listener;

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM t_order_service_item WHERE order_id IN "
            + "(SELECT id FROM t_order WHERE source_type = 'QUOTATION' AND source_id = ?)", QUOTATION_ID);
        jdbc.update("DELETE FROM t_order_cargo WHERE order_id IN "
            + "(SELECT id FROM t_order WHERE source_type = 'QUOTATION' AND source_id = ?)", QUOTATION_ID);
        jdbc.update("DELETE FROM t_order WHERE source_type = 'QUOTATION' AND source_id = ?", QUOTATION_ID);
        jdbc.update("DELETE FROM t_quotation_item WHERE quotation_id = ?", QUOTATION_ID);
        jdbc.update("DELETE FROM t_quotation WHERE id = ?", QUOTATION_ID);
        TenantContext.clear();
    }

    @Test
    @DisplayName("采纳 → 建一张委托单，source_type/source_id 与费用快照一致")
    void accept_createsOneOrder_withSourceAndLockedItems() {
        seed();

        listener.onAccepted(event());

        List<Long> orderIds = jdbc.queryForList(
            "SELECT id FROM t_order WHERE source_type = 'QUOTATION' AND source_id = ?",
            Long.class, QUOTATION_ID);
        assertThat(orderIds).hasSize(1);
        Long orderId = orderIds.get(0);
        String source = jdbc.queryForObject(
            "SELECT source FROM t_order_service_item WHERE order_id = ?", String.class, orderId);
        BigDecimal amount = jdbc.queryForObject(
            "SELECT amount FROM t_order_service_item WHERE order_id = ?", BigDecimal.class, orderId);
        assertThat(source).isEqualTo("QUOTATION");
        assertThat(amount).isEqualByComparingTo("100.00");
        Long converted = jdbc.queryForObject(
            "SELECT converted_order_id FROM t_quotation WHERE id = ?", Long.class, QUOTATION_ID);
        assertThat(converted).isEqualTo(orderId);
    }

    @Test
    @DisplayName("重复投递同一采纳事件 ⇒ 不建第二张委托单")
    void duplicateAccept_doesNotCreateSecondOrder() {
        seed();

        listener.onAccepted(event());
        listener.onAccepted(event());

        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM t_order WHERE source_type = 'QUOTATION' AND source_id = ?",
            Integer.class, QUOTATION_ID);
        assertThat(count).isEqualTo(1);
    }

    private static QuotationEvent.Accepted event() {
        return new QuotationEvent.Accepted(1L, QUOTATION_ID, null, CUSTOMER_ID, null);
    }

    private void seed() {
        jdbc.update("INSERT INTO t_quotation (id, tenant_id, quotation_no, customer_id, type, "
                + "origin_port, dest_port, trade_direction, incoterms, service_type, "
                + "quotation_status, approval_status, total_amount, subtotal_amount, discount_amount, "
                + "gross_profit, gross_margin_pct, cost_total, currency_code, valid_days, "
                + "fx_from, fx_to, locked_fx_rate, price_locked_at, "
                + "created_at, updated_at, version, deleted) "
                + "VALUES (?, 1, ?, ?, 'SEA', 'SHA', 'LAX', 'EXPORT', 'FOB', 'P2P', "
                + "'ACCEPTED', 'APPROVED', 100.00, 100.00, 0, 20.00, 0.2000, 80.00, 'USD', 7, "
                + "'USD', 'USD', 1, NOW(), NOW(), NOW(), 0, 0)",
            QUOTATION_ID, "QT-4.13-CONV-" + QUOTATION_ID, CUSTOMER_ID);
        jdbc.update("INSERT INTO t_quotation_item (id, tenant_id, quotation_id, fee_type, fee_name, "
                + "fee_category, calc_basis, qty, unit_price, amount, currency_code, cost_amount, "
                + "rate_source, is_mandatory, is_tax_included, created_at, updated_at, version, deleted) "
                + "VALUES (?, 1, ?, 'OCEAN_FREIGHT', '海运费', 'BASE', 'TICKET', 1, 100, 100.00, "
                + "'USD', 80.00, 'PUBLIC', 0, 0, NOW(), NOW(), 0, 0)",
            ITEM_ID, QUOTATION_ID);
    }
}
