package com.lumen.integration;

import com.lumen.common.tenant.TenantContext;
import com.lumen.order.dto.CreateOrderRequest;
import com.lumen.order.service.OrderService;
import com.lumen.quotation.event.QuotationEvent;
import com.lumen.quotation.listener.QuotationAcceptedListener;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** 4.13 Task 8 —— 转委托失败时报价不进入半状态. */
@DisplayName("QuotationConversionFailure IT")
class QuotationConversionFailureIT extends IntegrationBase {

    private static final long QUOTATION_ID = 992_101L;
    private static final long CUSTOMER_ID = 992_111L;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private QuotationAcceptedListener listener;
    @MockBean private OrderService orderService;

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM t_quotation_item WHERE quotation_id = ?", QUOTATION_ID);
        jdbc.update("DELETE FROM t_quotation WHERE id = ?", QUOTATION_ID);
        TenantContext.clear();
    }

    @Test
    @DisplayName("OrderService 抛异常 ⇒ 异常回传，报价仍是 ACCEPTED 且 converted_order_id 为空")
    void convert_failsWhenOrderServiceThrows_noQuotationStateLeak() {
        jdbc.update("INSERT INTO t_quotation (id, tenant_id, quotation_no, customer_id, "
                + "quotation_status, approval_status, total_amount, subtotal_amount, discount_amount, "
                + "gross_profit, gross_margin_pct, cost_total, currency_code, valid_days, "
                + "fx_from, fx_to, created_at, updated_at, version, deleted) "
                + "VALUES (?, 1, ?, ?, 'ACCEPTED', 'APPROVED', 100.00, 100.00, 0, 20.00, "
                + "0.2000, 80.00, 'USD', 7, 'USD', 'USD', NOW(), NOW(), 0, 0)",
            QUOTATION_ID, "QT-4.13-FAIL-" + QUOTATION_ID, CUSTOMER_ID);
        when(orderService.create(any(CreateOrderRequest.class)))
            .thenThrow(new IllegalStateException("order service down"));

        assertThatThrownBy(() -> listener.onAccepted(
            new QuotationEvent.Accepted(1L, QUOTATION_ID, null, CUSTOMER_ID, null)))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("order service down");

        String status = jdbc.queryForObject(
            "SELECT quotation_status FROM t_quotation WHERE id = ?", String.class, QUOTATION_ID);
        Object converted = jdbc.queryForObject(
            "SELECT converted_order_id FROM t_quotation WHERE id = ?", Object.class, QUOTATION_ID);
        assertThat(status).isEqualTo("ACCEPTED");
        assertThat(converted).isNull();
    }
}
