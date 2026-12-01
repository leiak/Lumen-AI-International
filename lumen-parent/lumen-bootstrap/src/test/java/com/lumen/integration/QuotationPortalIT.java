package com.lumen.integration;

import com.lumen.common.api.R;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** 4.13 Task 7 —— 门户报价采纳、过期校验与跨客户隔离. */
@DisplayName("QuotationPortal IT")
class QuotationPortalIT extends PortalOrderFixtureBase {

    private static final long QUOTATION_ID = 991_001L;
    private static final long EXPIRED_QUOTATION_ID = 991_002L;
    private static final long INQUIRY_ID = 991_011L;

    @Autowired
    private JdbcTemplate quotationJdbc;

    @AfterEach
    void cleanQuotationFixture() {
        quotationJdbc.update("DELETE FROM t_quotation WHERE id IN (?,?)", QUOTATION_ID, EXPIRED_QUOTATION_ID);
        quotationJdbc.update("DELETE FROM t_inquiry WHERE id = ?", INQUIRY_ID);
    }

    @Test
    @DisplayName("客户采纳有效报价 ⇒ 200 且落 ACCEPTED")
    void customerAccept_validQuote_ok() {
        seedQuotation(QUOTATION_ID, customer42Id, LocalDateTime.now().plusDays(1));
        String token = loginAsPortal(ALICE, ALICE_PWD);

        ResponseEntity<R> resp = postJson("/api/customer/quotations/" + QUOTATION_ID + "/accept",
            "{}", portalHeaders(token));

        assertThat(resp.getStatusCode().value()).isEqualTo(200);
        String status = quotationJdbc.queryForObject(
            "SELECT quotation_status FROM t_quotation WHERE id = ?", String.class, QUOTATION_ID);
        assertThat(status).isEqualTo("ACCEPTED");
    }

    @Test
    @DisplayName("客户采纳过期报价 ⇒ 410 且转 EXPIRED")
    void customerAccept_expiredQuote_410() {
        seedQuotation(EXPIRED_QUOTATION_ID, customer42Id, LocalDateTime.now().minusDays(1));
        String token = loginAsPortal(ALICE, ALICE_PWD);

        ResponseEntity<R> resp = postJson("/api/customer/quotations/" + EXPIRED_QUOTATION_ID + "/accept",
            "{}", portalHeaders(token));

        assertThat(resp.getStatusCode().value()).isEqualTo(410);
        String status = quotationJdbc.queryForObject(
            "SELECT quotation_status FROM t_quotation WHERE id = ?", String.class, EXPIRED_QUOTATION_ID);
        assertThat(status).isEqualTo("EXPIRED");
    }

    @Test
    @DisplayName("客户 A 不能读客户 B 的报价 ⇒ 403")
    void customerA_cannotReadCustomerB_403() {
        seedQuotation(QUOTATION_ID, customer42Id, LocalDateTime.now().plusDays(1));
        String carolToken = loginAsPortal(CAROL, CAROL_PWD);
        HttpHeaders h = portalHeaders(carolToken);

        ResponseEntity<R> get = getJson("/api/customer/quotations/" + QUOTATION_ID, h);
        ResponseEntity<R> accept = postJson("/api/customer/quotations/" + QUOTATION_ID + "/accept", "{}", h);

        assertThat(get.getStatusCode().value()).isEqualTo(403);
        assertThat(accept.getStatusCode().value()).isEqualTo(403);
    }

    private void seedQuotation(long id, long customerId, LocalDateTime validUntil) {
        quotationJdbc.update("INSERT INTO t_inquiry (id, tenant_id, inquiry_no, inquiry_status, customer_id, "
                + "created_at, updated_at, version, deleted) VALUES (?, 1, ?, 'QUOTED', ?, NOW(), NOW(), 0, 0)",
            INQUIRY_ID, "INQ-4.13-IT-" + id, customerId);
        quotationJdbc.update("INSERT INTO t_quotation (id, tenant_id, quotation_no, inquiry_id, customer_id, "
                + "quotation_status, approval_status, total_amount, subtotal_amount, discount_amount, "
                + "gross_profit, gross_margin_pct, cost_total, currency_code, valid_days, valid_until, "
                + "fx_from, fx_to, created_at, updated_at, version, deleted) "
                + "VALUES (?, 1, ?, ?, ?, 'SENT', 'APPROVED', 100.00, 100.00, 0, 20.00, 0.2000, 80.00, "
                + "'USD', 7, ?, 'USD', 'USD', NOW(), NOW(), 0, 0)",
            id, "QT-4.13-IT-" + id, INQUIRY_ID, customerId, validUntil);
    }
}
