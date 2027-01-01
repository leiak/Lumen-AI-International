package com.lumen.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lumen.common.api.R;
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
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 4.62 — 报价试算 + 费用行手工编辑 + 驳回重提 管理端 API IT：
 * - POST /quotations/compute 币种/折扣/覆盖价目行（不落库；低毛利 needsApproval=true）；
 * - PUT /quotations/{id}/items 重算金额/成本/毛利并替换费用行；
 * - DRAFT 低毛利提交 → 待审批 → 驳回 → 改价 → 重提 → 通过；
 * - 非可编辑状态 409(24004)、空行 422(24010)、零价 422(24011)、参数 400(24001)、缺单 404(24003)、无 token 401。
 */
@DisplayName("Quotation Trial & Edit API IT (4.62)")
class QuotationTrialEditIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final long INQUIRY_ID = 993_101L;
    private static final String RUN = UUID.randomUUID().toString().substring(0, 8);

    @Autowired private ObjectMapper om;
    @Autowired private JdbcTemplate jdbc;

    private String token;

    @BeforeEach
    void setUp() throws Exception {
        login();
        cleanup();
        seedInquiry();
    }

    @AfterEach
    void tearDown() {
        cleanup();
    }

    @Test
    @DisplayName("试算：币种/折扣/覆盖价目行 → 金额/毛利；低毛利 needsApproval=true；不落库")
    void compute_trial_returnsTotalsWithoutPersisting() throws Exception {
        JsonNode ok = postOk("/api/v1/quotations/compute",
                "{\"inquiryId\":" + INQUIRY_ID + ",\"currencyCode\":\"USD\",\"discountAmount\":20,"
                        + "\"feeRules\":[{\"feeType\":\"OCEAN_FREIGHT\",\"feeName\":\"海运费\","
                        + "\"feeCategory\":\"BASE\",\"calcBasis\":\"TICKET\",\"unitPrice\":200,"
                        + "\"costUnitPrice\":150,\"currencyCode\":\"USD\",\"rateSource\":\"PUBLIC\","
                        + "\"validFrom\":\"2026-01-01\"}]}");
        assertThat(ok.get("lines").size()).isEqualTo(1);
        JsonNode line = ok.get("lines").get(0);
        assertThat(line.get("feeType").asText()).isEqualTo("OCEAN_FREIGHT");
        assertThat(line.get("feeName").asText()).isEqualTo("海运费");
        assertThat(line.get("amount").decimalValue()).isEqualByComparingTo("200.00");
        assertThat(line.get("costAmount").decimalValue()).isEqualByComparingTo("150.00");
        assertThat(line.get("currencyCode").asText()).isEqualTo("USD");
        assertThat(ok.get("subtotalAmount").decimalValue()).isEqualByComparingTo("200.00");
        assertThat(ok.get("discountAmount").decimalValue()).isEqualByComparingTo("20.00");
        assertThat(ok.get("totalAmount").decimalValue()).isEqualByComparingTo("180.00");
        assertThat(ok.get("costTotal").decimalValue()).isEqualByComparingTo("150.00");
        assertThat(ok.get("grossProfit").decimalValue()).isEqualByComparingTo("30.00");
        assertThat(ok.get("grossMarginPct").decimalValue()).isEqualByComparingTo("0.1667");
        assertThat(ok.get("rateSource").asText()).isEqualTo("PUBLIC");
        assertThat(ok.get("needsApproval").asBoolean()).isFalse();

        // 低毛利：售价 162 - 折扣 20 = 142 < 成本 150 ⇒ 毛利率 -0.0563 < 8% ⇒ 需主管审批
        JsonNode low = postOk("/api/v1/quotations/compute",
                "{\"inquiryId\":" + INQUIRY_ID + ",\"currencyCode\":\"USD\",\"discountAmount\":20,"
                        + "\"feeRules\":[{\"feeType\":\"OCEAN_FREIGHT\",\"feeName\":\"海运费\","
                        + "\"feeCategory\":\"BASE\",\"calcBasis\":\"TICKET\",\"unitPrice\":162,"
                        + "\"costUnitPrice\":150,\"currencyCode\":\"USD\",\"rateSource\":\"PUBLIC\","
                        + "\"validFrom\":\"2026-01-01\"}]}");
        assertThat(low.get("totalAmount").decimalValue()).isEqualByComparingTo("142.00");
        assertThat(low.get("grossMarginPct").decimalValue()).isEqualByComparingTo("-0.0563");
        assertThat(low.get("needsApproval").asBoolean()).isTrue();

        // 试算不落库
        Integer created = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_quotation WHERE tenant_id=1 AND inquiry_id=?",
                Integer.class, INQUIRY_ID);
        assertThat(created).isZero();

        // inquiryId 缺失 400(24001)；询价不存在 404(24002)
        expectError(HttpMethod.POST, "/api/v1/quotations/compute", "{\"currencyCode\":\"USD\"}",
                400, 24001);
        expectError(HttpMethod.POST, "/api/v1/quotations/compute", "{\"inquiryId\":99999999}",
                404, 24002);
    }

    @Test
    @DisplayName("费用行编辑与驳回重提：建草稿 → 改价 → 低毛利提交待审 → 驳回 → 改价 → 重提 → 通过")
    void itemsEdit_andRejectedResubmit_closesLoop() throws Exception {
        // 1) 建草稿：单行 200（成本 150）
        JsonNode draft = postOk("/api/v1/quotations",
                "{\"inquiryId\":" + INQUIRY_ID + ",\"title\":\"4.62 改价闭环\","
                        + "\"currencyCode\":\"USD\",\"validDays\":7,\"discountAmount\":0,"
                        + "\"feeRules\":[{\"feeType\":\"OCEAN_FREIGHT\",\"feeName\":\"海运费\","
                        + "\"feeCategory\":\"BASE\",\"calcBasis\":\"TICKET\",\"unitPrice\":200,"
                        + "\"costUnitPrice\":150,\"currencyCode\":\"USD\",\"rateSource\":\"PUBLIC\","
                        + "\"validFrom\":\"2026-01-01\"}]}");
        long quotationId = draft.get("id").asLong();
        assertThat(draft.get("quotationStatus").asText()).isEqualTo("DRAFT");
        assertThat(draft.get("items").size()).isEqualTo(1);

        // 2) 改费用行：两行（海运费 160 + 码头费 2×50），折扣 20 → 小计 260 / 总额 240 / 成本 210 / 毛利 30 / 12.5%
        JsonNode edited = putOk("/api/v1/quotations/" + quotationId + "/items",
                "{\"discountAmount\":20,\"items\":["
                        + "{\"feeType\":\"OCEAN_FREIGHT\",\"feeName\":\"海运费\",\"feeCategory\":\"BASE\","
                        + "\"calcBasis\":\"TICKET\",\"qty\":1,\"unitPrice\":160,\"costAmount\":150,\"currencyCode\":\"USD\"},"
                        + "{\"feeType\":\"THC\",\"feeName\":\"码头费\",\"feeCategory\":\"SURCHARGE\","
                        + "\"calcBasis\":\"CONTAINER\",\"qty\":2,\"unitPrice\":50,\"costAmount\":60}]}");
        assertThat(edited.get("quotationStatus").asText()).isEqualTo("DRAFT");
        assertThat(edited.get("subtotalAmount").decimalValue()).isEqualByComparingTo("260.00");
        assertThat(edited.get("discountAmount").decimalValue()).isEqualByComparingTo("20.00");
        assertThat(edited.get("totalAmount").decimalValue()).isEqualByComparingTo("240.00");
        assertThat(edited.get("costTotal").decimalValue()).isEqualByComparingTo("210.00");
        assertThat(edited.get("grossProfit").decimalValue()).isEqualByComparingTo("30.00");
        assertThat(edited.get("grossMarginPct").decimalValue()).isEqualByComparingTo("0.1250");
        assertThat(edited.get("items").size()).isEqualTo(2);
        JsonNode thc = edited.get("items").get(1);
        assertThat(thc.get("feeType").asText()).isEqualTo("THC");
        assertThat(thc.get("amount").decimalValue()).isEqualByComparingTo("100.00");
        assertThat(thc.get("currencyCode").asText()).isEqualTo("USD");
        assertThat(edited.get("items").get(0).get("rateSource").asText()).isEqualTo("MANUAL");

        // 3) 再改为低毛利（单行 155，成本 150，折扣 0 ⇒ 3.23% < 8%）
        JsonNode lowMargin = putOk("/api/v1/quotations/" + quotationId + "/items",
                "{\"discountAmount\":0,\"items\":["
                        + "{\"feeType\":\"OCEAN_FREIGHT\",\"feeName\":\"海运费\",\"feeCategory\":\"BASE\","
                        + "\"calcBasis\":\"TICKET\",\"qty\":1,\"unitPrice\":155,\"costAmount\":150,\"currencyCode\":\"USD\"}]}");
        assertThat(lowMargin.get("items").size()).isEqualTo(1);
        assertThat(lowMargin.get("totalAmount").decimalValue()).isEqualByComparingTo("155.00");
        assertThat(lowMargin.get("grossMarginPct").decimalValue()).isEqualByComparingTo("0.0323");

        // 4) 提交 → 低毛利待审批
        JsonNode submitted = postOk("/api/v1/quotations/" + quotationId + "/submit", "");
        assertThat(submitted.get("quotationStatus").asText()).isEqualTo("PENDING_APPROVAL");
        assertThat(submitted.get("approvalStatus").asText()).isEqualTo("PENDING_APPROVAL");

        // 5) 审批中不可编辑费用行 → 409(24004)
        expectError(HttpMethod.PUT, "/api/v1/quotations/" + quotationId + "/items",
                singleItemBody("300"), 409, 24004);

        // 6) 主管驳回 → APPROVAL_REJECTED
        JsonNode rejected = postOk("/api/v1/quotations/" + quotationId + "/reject",
                "{\"reason\":\"毛利率低于红线\"}");
        assertThat(rejected.get("quotationStatus").asText()).isEqualTo("APPROVAL_REJECTED");

        // 7) 驳回后可改价（300，毛利率 50%）→ 仍为 APPROVAL_REJECTED
        JsonNode repriced = putOk("/api/v1/quotations/" + quotationId + "/items",
                singleItemBody("300"));
        assertThat(repriced.get("quotationStatus").asText()).isEqualTo("APPROVAL_REJECTED");
        assertThat(repriced.get("totalAmount").decimalValue()).isEqualByComparingTo("300.00");
        assertThat(repriced.get("grossMarginPct").decimalValue()).isEqualByComparingTo("0.5000");

        // 8) 重提（APPROVAL_REJECTED → PENDING_APPROVAL）→ 审批通过
        JsonNode resubmitted = postOk("/api/v1/quotations/" + quotationId + "/submit", "");
        assertThat(resubmitted.get("quotationStatus").asText()).isEqualTo("PENDING_APPROVAL");
        JsonNode approved = postOk("/api/v1/quotations/" + quotationId + "/approve", "");
        assertThat(approved.get("quotationStatus").asText()).isEqualTo("APPROVED");

        // 9) 已通过不可再编辑 → 409(24004)；详情保留最终费用行
        expectError(HttpMethod.PUT, "/api/v1/quotations/" + quotationId + "/items",
                singleItemBody("350"), 409, 24004);
        JsonNode detail = getOk("/api/v1/quotations/" + quotationId);
        assertThat(detail.get("quotationStatus").asText()).isEqualTo("APPROVED");
        assertThat(detail.get("totalAmount").decimalValue()).isEqualByComparingTo("300.00");
        assertThat(detail.get("items").size()).isEqualTo(1);
        assertThat(detail.get("items").get(0).get("unitPrice").decimalValue()).isEqualByComparingTo("300");
    }

    @Test
    @DisplayName("费用行编辑守卫：空行 422(24010)、零价 422(24011)、参数 400(24001)、缺单 404(24003)、无 token 401")
    void itemsEdit_guards() throws Exception {
        JsonNode draft = postOk("/api/v1/quotations",
                "{\"inquiryId\":" + INQUIRY_ID + ",\"title\":\"4.62 守卫\",\"currencyCode\":\"USD\","
                        + "\"validDays\":7,\"discountAmount\":0,"
                        + "\"feeRules\":[{\"feeType\":\"OCEAN_FREIGHT\",\"feeName\":\"海运费\","
                        + "\"feeCategory\":\"BASE\",\"calcBasis\":\"TICKET\",\"unitPrice\":200,"
                        + "\"costUnitPrice\":150,\"currencyCode\":\"USD\",\"rateSource\":\"PUBLIC\","
                        + "\"validFrom\":\"2026-01-01\"}]}");
        long id = draft.get("id").asLong();

        expectError(HttpMethod.PUT, "/api/v1/quotations/" + id + "/items",
                "{\"items\":[]}", 422, 24010);
        expectError(HttpMethod.PUT, "/api/v1/quotations/" + id + "/items",
                "{\"discountAmount\":50,\"items\":[{\"feeType\":\"OCEAN_FREIGHT\",\"feeName\":\"海运费\","
                        + "\"calcBasis\":\"TICKET\",\"qty\":1,\"unitPrice\":50,\"costAmount\":10,"
                        + "\"currencyCode\":\"USD\"}]}", 422, 24011);
        expectError(HttpMethod.PUT, "/api/v1/quotations/" + id + "/items",
                "{\"items\":[{\"feeName\":\"海运费\",\"calcBasis\":\"TICKET\",\"qty\":1,"
                        + "\"unitPrice\":100,\"currencyCode\":\"USD\"}]}", 400, 24001);
        expectError(HttpMethod.PUT, "/api/v1/quotations/" + id + "/items",
                "{\"items\":[{\"feeType\":\"OCEAN_FREIGHT\",\"feeName\":\"海运费\",\"calcBasis\":\"TICKET\","
                        + "\"qty\":-1,\"unitPrice\":100,\"currencyCode\":\"USD\"}]}", 400, 24001);
        expectError(HttpMethod.PUT, "/api/v1/quotations/99999999/items",
                singleItemBody("100"), 404, 24003);

        // 失败请求不能污染草稿：仍为原 1 行 200.00
        JsonNode after = getOk("/api/v1/quotations/" + id);
        assertThat(after.get("totalAmount").decimalValue()).isEqualByComparingTo("200.00");
        assertThat(after.get("items").size()).isEqualTo(1);

        // 无 token 401
        HttpHeaders noAuth = new HttpHeaders();
        noAuth.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> r1 = rest.exchange("/api/v1/quotations/compute", HttpMethod.POST,
                new HttpEntity<>("{\"inquiryId\":" + INQUIRY_ID + "}", noAuth), String.class);
        assertThat(r1.getStatusCode().value()).isEqualTo(401);
        ResponseEntity<String> r2 = rest.exchange("/api/v1/quotations/" + id + "/items", HttpMethod.PUT,
                new HttpEntity<>(singleItemBody("100"), noAuth), String.class);
        assertThat(r2.getStatusCode().value()).isEqualTo(401);
    }

    // ---------------------------------------------------------------- helpers

    private static String singleItemBody(String unitPrice) {
        return "{\"discountAmount\":0,\"items\":[{\"feeType\":\"OCEAN_FREIGHT\",\"feeName\":\"海运费\","
                + "\"feeCategory\":\"BASE\",\"calcBasis\":\"TICKET\",\"qty\":1,\"unitPrice\":" + unitPrice
                + ",\"costAmount\":150,\"currencyCode\":\"USD\"}]}";
    }

    private void seedInquiry() {
        jdbc.update("INSERT INTO t_inquiry (id, tenant_id, inquiry_no, inquiry_status, customer_id, type, "
                        + "origin_port, dest_port, container_type, container_qty, total_qty, total_weight_kg, "
                        + "total_volume_cbm, etd, created_at, updated_at, version, deleted) "
                        + "VALUES (?, 1, ?, 'QUOTING', 42, 'SEA', 'SHA', 'LAX', '40HC', 2, 10, 1000, 10, "
                        + "'2026-12-20', NOW(), NOW(), 0, 0)",
                INQUIRY_ID, "INQ-462-" + RUN);
    }

    private void login() {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        String loginBody = "{\"tenantId\":1,\"username\":\"admin\",\"password\":\"admin123\"}";
        @SuppressWarnings("unchecked")
        ResponseEntity<R> resp = rest.exchange("/api/v1/auth/login", HttpMethod.POST,
                new HttpEntity<>(loginBody, h), R.class);
        assertThat(resp.getStatusCode().value()).isEqualTo(200);
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) resp.getBody().getData();
        token = (String) data.get("accessToken");
        assertThat(token).isNotBlank();
    }

    private HttpHeaders authHeaders() {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.setBearerAuth(token);
        return h;
    }

    private JsonNode getOk(String path) throws Exception {
        ResponseEntity<String> resp = rest.exchange(path, HttpMethod.GET,
                new HttpEntity<>(authHeaders()), String.class);
        return expectOk(path, resp);
    }

    private JsonNode postOk(String path, String body) throws Exception {
        ResponseEntity<String> resp = rest.exchange(path, HttpMethod.POST,
                new HttpEntity<>(body, authHeaders()), String.class);
        return expectOk(path, resp);
    }

    private JsonNode putOk(String path, String body) throws Exception {
        ResponseEntity<String> resp = rest.exchange(path, HttpMethod.PUT,
                new HttpEntity<>(body, authHeaders()), String.class);
        return expectOk(path, resp);
    }

    private JsonNode expectOk(String path, ResponseEntity<String> resp) throws Exception {
        assertThat(resp.getStatusCode().value())
                .as("%s 应 200，实际响应: %s", path, resp.getBody())
                .isEqualTo(200);
        JsonNode root = om.readTree(resp.getBody());
        assertThat(root.get("code").asInt()).as("%s 响应 code", path).isZero();
        return root.get("data");
    }

    private void expectError(HttpMethod method, String path, String body, int status, int code)
            throws Exception {
        ResponseEntity<String> resp = rest.exchange(path, method,
                new HttpEntity<>(body, authHeaders()), String.class);
        assertThat(resp.getStatusCode().value())
                .as("%s 应 %d，实际 %d 响应: %s", path, status, resp.getStatusCode().value(), resp.getBody())
                .isEqualTo(status);
        assertThat(om.readTree(resp.getBody()).get("code").asInt())
                .as("%s 错误码", path).isEqualTo(code);
    }

    private void cleanup() {
        jdbc.update("DELETE FROM t_event_outbox WHERE aggregate_type='QUOTATION' "
                + "AND aggregate_id IN (SELECT CAST(id AS CHAR) FROM t_quotation WHERE tenant_id=1 AND inquiry_id=?)",
                INQUIRY_ID);
        jdbc.update("DELETE FROM t_quotation_item WHERE quotation_id IN "
                + "(SELECT id FROM t_quotation WHERE tenant_id=1 AND inquiry_id=?)", INQUIRY_ID);
        jdbc.update("DELETE FROM t_quotation WHERE tenant_id=1 AND inquiry_id=?", INQUIRY_ID);
        jdbc.update("DELETE FROM t_inquiry_cargo WHERE inquiry_id=?", INQUIRY_ID);
        jdbc.update("DELETE FROM t_inquiry WHERE id=?", INQUIRY_ID);
    }
}
