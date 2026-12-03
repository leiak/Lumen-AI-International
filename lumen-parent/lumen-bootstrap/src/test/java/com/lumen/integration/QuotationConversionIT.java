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
    private static final long INQUIRY_ID = 992_031L;
    private static final long CARGO_ID = 992_041L;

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
        jdbc.update("DELETE FROM t_inquiry_cargo WHERE inquiry_id = ?", INQUIRY_ID);
        jdbc.update("DELETE FROM t_inquiry WHERE id = ?", INQUIRY_ID);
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
        // 遗留收口 L2：真实货物复制 + 来源费用项 id
        String cargoName = jdbc.queryForObject(
            "SELECT cargo_name_cn FROM t_order_cargo WHERE order_id = ?", String.class, orderId);
        String hsCode = jdbc.queryForObject(
            "SELECT hs_code FROM t_order_cargo WHERE order_id = ?", String.class, orderId);
        Long sourceItemId = jdbc.queryForObject(
            "SELECT source_quotation_item_id FROM t_order_service_item WHERE order_id = ?",
            Long.class, orderId);
        assertThat(cargoName).isEqualTo("真实品名");
        assertThat(hsCode).isEqualTo("8471300000");
        assertThat(sourceItemId).isEqualTo(ITEM_ID);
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
        jdbc.update("INSERT INTO t_inquiry (id, tenant_id, inquiry_no, inquiry_status, customer_id, "
                + "created_at, updated_at, version, deleted) "
                + "VALUES (?, 1, ?, 'QUOTED', ?, NOW(), NOW(), 0, 0)",
            INQUIRY_ID, "INQ-4.13-CONV-" + INQUIRY_ID, CUSTOMER_ID);
        jdbc.update("INSERT INTO t_inquiry_cargo (id, tenant_id, inquiry_id, cargo_name_cn, "
                + "cargo_name_en, hs_code, pkg_type, qty, unit, weight_kg, volume_cbm, "
                + "is_stackable, currency_code, created_at, updated_at, version, deleted) "
                + "VALUES (?, 1, ?, '真实品名', 'real cargo', '8471300000', 'CARTON', 2, 'PCS', "
                + "20, 1.5, 0, 'USD', NOW(), NOW(), 0, 0)",
            CARGO_ID, INQUIRY_ID);
        jdbc.update("INSERT INTO t_quotation (id, tenant_id, quotation_no, inquiry_id, customer_id, type, "
                + "origin_port, dest_port, trade_direction, incoterms, service_type, "
                + "quotation_status, approval_status, total_amount, subtotal_amount, discount_amount, "
                + "gross_profit, gross_margin_pct, cost_total, currency_code, valid_days, "
                + "fx_from, fx_to, locked_fx_rate, price_locked_at, "
                + "created_at, updated_at, version, deleted) "
                + "VALUES (?, 1, ?, ?, ?, 'SEA', 'SHA', 'LAX', 'EXPORT', 'FOB', 'P2P', "
                + "'ACCEPTED', 'APPROVED', 100.00, 100.00, 0, 20.00, 0.2000, 80.00, 'USD', 7, "
                + "'USD', 'USD', 1, NOW(), NOW(), NOW(), 0, 0)",
            QUOTATION_ID, "QT-4.13-CONV-" + QUOTATION_ID, INQUIRY_ID, CUSTOMER_ID);
        jdbc.update("INSERT INTO t_quotation_item (id, tenant_id, quotation_id, fee_type, fee_name, "
                + "fee_category, calc_basis, qty, unit_price, amount, currency_code, cost_amount, "
                + "rate_source, is_mandatory, is_tax_included, created_at, updated_at, version, deleted) "
                + "VALUES (?, 1, ?, 'OCEAN_FREIGHT', '海运费', 'BASE', 'TICKET', 1, 100, 100.00, "
                + "'USD', 80.00, 'PUBLIC', 0, 0, NOW(), NOW(), 0, 0)",
            ITEM_ID, QUOTATION_ID);
    }
}
