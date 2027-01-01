package com.lumen.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 4.60 — 客户门户询价/报价与订舱/单证只读 API IT：
 * 列表仅本客户可见、报价内部态隐藏、跨客户 403、单证列表按订舱归属、无 token 401。
 */
@DisplayName("Portal ReadOnly API IT (4.60)")
class PortalReadOnlyApiIT extends PortalOrderFixtureBase {

    private static final long ORDER_A = 980_101L;
    private static final long ORDER_B = 980_102L;
    private static final long BOOKING_A = 980_201L;
    private static final long BOOKING_B = 980_202L;
    private static final long BL_A = 980_301L;
    private static final long SI_A = 980_401L;
    private static final long CONTAINER_A = 980_501L;
    private static final long INQ_A = 980_601L;
    private static final long INQ_B = 980_602L;
    private static final long QUOTE_A = 980_701L;
    private static final long QUOTE_A_DRAFT = 980_702L;
    private static final long QUOTE_B = 980_703L;

    @Autowired private ObjectMapper om;

    @BeforeEach
    void seedReadOnlyFixture() {
        cleanup();
        seedOrder(ORDER_A, "ORD-460-A", customer42Id);
        seedOrder(ORDER_B, "ORD-460-B", customer99Id);
        seedBooking(BOOKING_A, "BK-460-A", ORDER_A);
        seedBooking(BOOKING_B, "BK-460-B", ORDER_B);
        jdbc.update("INSERT INTO t_bill_of_lading (id, tenant_id, bl_no, booking_id, order_id, bl_type, "
                        + "bl_status, release_type, freight_term, total_pkgs, total_weight, total_volume, "
                        + "created_at, updated_at, deleted, version) "
                        + "VALUES (?, 1, ?, ?, ?, 'ORIGINAL', 'PENDING_CONFIRM', 'ORIGINAL', 'PREPAID', "
                        + "10, 20000, 60, NOW(), NOW(), 0, 0)",
                BL_A, "BL-460-A", BOOKING_A, ORDER_A);
        jdbc.update("INSERT INTO t_shipping_instruction (id, tenant_id, si_no, booking_id, si_status, "
                        + "vgm_weight_kg, vgm_method, vgm_cert_no, created_at, updated_at, deleted, version) "
                        + "VALUES (?, 1, ?, ?, 'SUBMITTED', 20000, 'WEIGH', 'VGM-460-A', NOW(), NOW(), 0, 0)",
                SI_A, "SI-460-A", BOOKING_A);
        jdbc.update("INSERT INTO t_container (id, tenant_id, container_no, booking_id, bl_id, "
                        + "container_type_code, seal_no, current_status, created_at, updated_at, deleted, version) "
                        + "VALUES (?, 1, 'MSKU4600001', ?, ?, '40HC', 'S1', 'GATED_IN', NOW(), NOW(), 0, 0)",
                CONTAINER_A, BOOKING_A, BL_A);
        seedInquiry(INQ_A, "INQ-460-A", customer42Id);
        seedInquiry(INQ_B, "INQ-460-B", customer99Id);
        seedQuotation(QUOTE_A, "QT-460-A", INQ_A, customer42Id, "SENT");
        seedQuotation(QUOTE_A_DRAFT, "QT-460-A2", INQ_A, customer42Id, "DRAFT");
        seedQuotation(QUOTE_B, "QT-460-B", INQ_B, customer99Id, "SENT");
    }

    @AfterEach
    void cleanReadOnlyFixture() {
        cleanup();
    }

    @Test
    @DisplayName("报价列表仅本客户可见态；内部态 DRAFT 列表不可见、按 id 读 404；跨客户 403")
    void quotations_onlyOwnVisibleStatuses() throws Exception {
        String alice = loginAsPortal(ALICE, ALICE_PWD);

        ResponseEntity<String> list = get("/api/customer/quotations", alice);
        assertThat(list.getStatusCode().value()).isEqualTo(200);
        JsonNode rows = om.readTree(list.getBody()).get("data");
        assertThat(rows.size()).isEqualTo(1);
        assertThat(rows.get(0).get("id").asLong()).isEqualTo(QUOTE_A);
        assertThat(rows.get(0).get("quotationStatus").asText()).isEqualTo("SENT");

        ResponseEntity<String> sentOnly = get("/api/customer/quotations?status=SENT", alice);
        assertThat(om.readTree(sentOnly.getBody()).get("data").size()).isEqualTo(1);

        ResponseEntity<String> draftFiltered = get("/api/customer/quotations?status=DRAFT", alice);
        assertThat(om.readTree(draftFiltered.getBody()).get("data").size()).isZero();

        ResponseEntity<String> ownDraft = get("/api/customer/quotations/" + QUOTE_A_DRAFT, alice);
        assertThat(ownDraft.getStatusCode().value()).isEqualTo(404);
        assertThat(om.readTree(ownDraft.getBody()).get("code").asInt()).isEqualTo(24003);

        ResponseEntity<String> other = get("/api/customer/quotations/" + QUOTE_B, alice);
        assertThat(other.getStatusCode().value()).isEqualTo(403);
        assertThat(om.readTree(other.getBody()).get("code").asInt()).isEqualTo(24007);
    }

    @Test
    @DisplayName("询价列表仅本客户；跨客户读询价详情 403")
    void inquiries_onlyOwn_andOwnershipGuard() throws Exception {
        String alice = loginAsPortal(ALICE, ALICE_PWD);

        ResponseEntity<String> list = get("/api/customer/inquiries", alice);
        assertThat(list.getStatusCode().value()).isEqualTo(200);
        JsonNode rows = om.readTree(list.getBody()).get("data");
        assertThat(rows.size()).isEqualTo(1);
        assertThat(rows.get(0).get("id").asLong()).isEqualTo(INQ_A);

        ResponseEntity<String> own = get("/api/customer/inquiries/" + INQ_A, alice);
        assertThat(own.getStatusCode().value()).isEqualTo(200);

        ResponseEntity<String> other = get("/api/customer/inquiries/" + INQ_B, alice);
        assertThat(other.getStatusCode().value()).isEqualTo(403);
        assertThat(om.readTree(other.getBody()).get("code").asInt()).isEqualTo(24007);
    }

    @Test
    @DisplayName("订舱列表/详情仅本客户；跨客户订舱及其单证列表 403(25012)")
    void bookings_onlyOwn_andDocumentsGuarded() throws Exception {
        String alice = loginAsPortal(ALICE, ALICE_PWD);

        ResponseEntity<String> list = get("/api/customer/bookings", alice);
        assertThat(list.getStatusCode().value()).isEqualTo(200);
        JsonNode rows = om.readTree(list.getBody()).get("data");
        assertThat(rows.size()).isEqualTo(1);
        assertThat(rows.get(0).get("id").asLong()).isEqualTo(BOOKING_A);
        assertThat(rows.get(0).get("bookingNo").asText()).isEqualTo("BK-460-A");

        ResponseEntity<String> detail = get("/api/customer/bookings/" + BOOKING_A, alice);
        assertThat(detail.getStatusCode().value()).isEqualTo(200);
        assertThat(om.readTree(detail.getBody()).get("data").get("vesselName").asText())
                .isEqualTo("EVER GIVEN");

        ResponseEntity<String> bls = get("/api/customer/bookings/" + BOOKING_A + "/bls", alice);
        assertThat(bls.getStatusCode().value()).isEqualTo(200);
        JsonNode blRows = om.readTree(bls.getBody()).get("data");
        assertThat(blRows.size()).isEqualTo(1);
        assertThat(blRows.get(0).get("id").asLong()).isEqualTo(BL_A);
        assertThat(blRows.get(0).get("blStatus").asText()).isEqualTo("PENDING_CONFIRM");

        ResponseEntity<String> sis = get("/api/customer/bookings/" + BOOKING_A + "/sis", alice);
        assertThat(sis.getStatusCode().value()).isEqualTo(200);
        JsonNode siRows = om.readTree(sis.getBody()).get("data");
        assertThat(siRows.size()).isEqualTo(1);
        assertThat(siRows.get(0).get("vgmCertNo").asText()).isEqualTo("VGM-460-A");

        ResponseEntity<String> containers = get(
                "/api/customer/bookings/" + BOOKING_A + "/containers", alice);
        assertThat(containers.getStatusCode().value()).isEqualTo(200);
        JsonNode cRows = om.readTree(containers.getBody()).get("data");
        assertThat(cRows.size()).isEqualTo(1);
        assertThat(cRows.get(0).get("currentStatus").asText()).isEqualTo("GATED_IN");

        // 既有 CustomerBlController 门户读单
        ResponseEntity<String> bl = get("/api/customer/bl/" + BL_A, alice);
        assertThat(bl.getStatusCode().value()).isEqualTo(200);

        // 跨客户：订舱详情与三个单证列表全部 403 / 25012
        for (String path : new String[]{"/api/customer/bookings/" + BOOKING_B,
                "/api/customer/bookings/" + BOOKING_B + "/bls",
                "/api/customer/bookings/" + BOOKING_B + "/sis",
                "/api/customer/bookings/" + BOOKING_B + "/containers"}) {
            ResponseEntity<String> r = get(path, alice);
            assertThat(r.getStatusCode().value()).as(path).isEqualTo(403);
            assertThat(om.readTree(r.getBody()).get("code").asInt()).as(path).isEqualTo(25012);
        }
    }

    @Test
    @DisplayName("无 token 访问门户只读端点均 401")
    void unauthenticated401() {
        HttpHeaders noAuth = new HttpHeaders();
        noAuth.setContentType(MediaType.APPLICATION_JSON);
        for (String path : new String[]{"/api/customer/bookings", "/api/customer/quotations",
                "/api/customer/inquiries", "/api/customer/bookings/" + BOOKING_A + "/bls"}) {
            ResponseEntity<String> r = rest.exchange(path, HttpMethod.GET,
                    new HttpEntity<>(noAuth), String.class);
            assertThat(r.getStatusCode().value()).as(path).isEqualTo(401);
        }
    }

    // ---------------------------------------------------------------- helpers

    private ResponseEntity<String> get(String path, String token) {
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth(token);
        h.set("X-Tenant-Id", "1");
        h.setContentType(MediaType.APPLICATION_JSON);
        return rest.exchange(path, HttpMethod.GET, new HttpEntity<>(h), String.class);
    }

    private void seedOrder(long id, String orderNo, long customerId) {
        jdbc.update("INSERT INTO t_order (id, tenant_id, order_no, business_type, customer_id, "
                        + "trade_direction, incoterms, service_type, order_status, created_at, updated_at, "
                        + "deleted, version) "
                        + "VALUES (?, 1, ?, 'FCL', ?, 'EXPORT', 'FOB', 'PORT_TO_PORT', 'CONFIRMED', "
                        + "NOW(), NOW(), 0, 1)",
                id, orderNo, customerId);
    }

    private void seedBooking(long id, String bookingNo, long orderId) {
        jdbc.update("INSERT INTO t_booking (id, tenant_id, booking_no, order_id, vessel_name, voyage_no, "
                        + "origin_port, dest_port, booking_status, booking_channel, request_id, "
                        + "gateway_attempts, created_at, updated_at, deleted, version) "
                        + "VALUES (?, 1, ?, ?, 'EVER GIVEN', '001E', 'SHA', 'LAX', 'CONFIRMED', 'EMAIL', ?, "
                        + "0, NOW(), NOW(), 0, 0)",
                id, bookingNo, orderId, "REQ-460-" + id);
    }

    private void seedInquiry(long id, String inquiryNo, long customerId) {
        jdbc.update("INSERT INTO t_inquiry (id, tenant_id, inquiry_no, inquiry_status, customer_id, "
                        + "origin_port, dest_port, created_at, updated_at, version, deleted) "
                        + "VALUES (?, 1, ?, 'QUOTED', ?, 'SHA', 'LAX', NOW(), NOW(), 0, 0)",
                id, inquiryNo, customerId);
    }

    private void seedQuotation(long id, String quotationNo, long inquiryId, long customerId,
                               String status) {
        jdbc.update("INSERT INTO t_quotation (id, tenant_id, quotation_no, inquiry_id, customer_id, "
                        + "quotation_status, approval_status, total_amount, subtotal_amount, discount_amount, "
                        + "gross_profit, gross_margin_pct, cost_total, currency_code, valid_days, valid_until, "
                        + "fx_from, fx_to, created_at, updated_at, version, deleted) "
                        + "VALUES (?, 1, ?, ?, ?, ?, 'APPROVED', 100.00, 100.00, 0, 20.00, 0.2000, 80.00, "
                        + "'USD', 7, ?, 'USD', 'USD', NOW(), NOW(), 0, 0)",
                id, quotationNo, inquiryId, customerId, status, LocalDateTime.now().plusDays(7));
    }

    private void cleanup() {
        jdbc.update("DELETE FROM t_bl_cargo WHERE bl_id = ?", BL_A);
        jdbc.update("DELETE FROM t_bill_of_lading WHERE id = ?", BL_A);
        jdbc.update("DELETE FROM t_shipping_instruction WHERE id = ?", SI_A);
        jdbc.update("DELETE FROM t_container WHERE id = ?", CONTAINER_A);
        jdbc.update("DELETE FROM t_booking WHERE id IN (?,?)", BOOKING_A, BOOKING_B);
        jdbc.update("DELETE FROM t_order WHERE id IN (?,?)", ORDER_A, ORDER_B);
        jdbc.update("DELETE FROM t_quotation WHERE id IN (?,?,?)", QUOTE_A, QUOTE_A_DRAFT, QUOTE_B);
        jdbc.update("DELETE FROM t_inquiry WHERE id IN (?,?)", INQ_A, INQ_B);
    }
}
