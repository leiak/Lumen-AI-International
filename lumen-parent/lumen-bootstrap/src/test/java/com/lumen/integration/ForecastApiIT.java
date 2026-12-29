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

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 4.55 — 需求预测 HTTP API IT：admin 登录 → 创建/列表/详情/执行/校准 + 无 token 401 + 参数非法 400.
 */
@DisplayName("Forecast API IT (4.55)")
class ForecastApiIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final long CUST_A = 955311L;
    private static final long ORIGIN = 955411L;
    private static final long DEST = 955412L;
    private static final String ORDER_PREFIX = "FC-API-" + UUID.randomUUID().toString().substring(0, 8) + "-";

    @Autowired private ObjectMapper om;
    @Autowired private JdbcTemplate jdbc;

    private String token;

    @BeforeEach
    void setUp() throws Exception {
        login();
        cleanup();
        seedOrder("1", "100.000", LocalDateTime.of(2026, 10, 10, 10, 0));
        seedOrder("2", "200.000", LocalDateTime.of(2026, 11, 15, 10, 0));
        seedOrder("3", "300.000", LocalDateTime.of(2026, 12, 5, 9, 0));
    }

    @AfterEach
    void tearDown() {
        cleanup();
    }

    @Test
    @DisplayName("预测 API：POST 创建 → GET 列表/详情 → execute → 补实际 recalibrate")
    void forecastRunApiFlow() throws Exception {
        String createBody = "{\"dimensionType\":\"GLOBAL\",\"granularity\":\"MONTH\","
                + "\"lookbackPeriods\":3,\"horizonPeriods\":2,\"confidencePct\":90,"
                + "\"asOfDate\":\"2027-01-15\",\"remark\":\"API 预测\"}";
        ResponseEntity<String> createResp = rest.exchange("/api/v1/forecast/runs", HttpMethod.POST,
                new HttpEntity<>(createBody, authHeaders()), String.class);
        JsonNode created = expectOk("/api/v1/forecast/runs", createResp);
        assertThat(created.get("status").asText()).isEqualTo("PENDING");
        assertThat(created.get("runNo").asText()).startsWith("FC");
        assertThat(created.get("asOfDate").asText()).isEqualTo("2027-01-15");
        long id = created.get("id").asLong();

        JsonNode page = getOk("/api/v1/forecast/runs?keyword=FC&pageNum=1&pageSize=10");
        boolean found = false;
        for (JsonNode rec : page.get("records")) {
            if (rec.get("id").asLong() == id) {
                found = true;
            }
        }
        assertThat(found).as("列表应包含新建预测批次").isTrue();

        JsonNode executed = postOk("/api/v1/forecast/runs/" + id + "/execute");
        assertThat(executed.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(executed.get("items")).hasSize(2);
        assertThat(executed.get("items").get(0).get("forecastQty").decimalValue())
                .isEqualByComparingTo("200.0000");
        assertThat(executed.get("items").get(0).get("lowerBound").decimalValue())
                .isEqualByComparingTo("65.6863");
        assertThat(executed.get("items").get(0).get("upperBound").decimalValue())
                .isEqualByComparingTo("334.3137");

        JsonNode detail = getOk("/api/v1/forecast/runs/" + id);
        assertThat(detail.get("items")).hasSize(2);
        assertThat(detail.get("items").get(0).get("periodStart").asText()).isEqualTo("2027-01-01");
        assertThat(detail.get("items").get(0).get("periodEnd").asText()).isEqualTo("2027-01-31");
        assertThat(detail.get("items").get(0).get("alertFlag").asBoolean()).isFalse();
        assertThat(detail.get("items").get(1).get("periodStart").asText()).isEqualTo("2027-02-01");
        assertThat(detail.get("items").get(1).get("periodEnd").asText()).isEqualTo("2027-02-28");

        // 补 2027-01 实际 150 → 校准：absError=50, mape=33.3333
        seedOrder("4", "150.000", LocalDateTime.of(2027, 1, 12, 10, 0));
        JsonNode calibrated = postOk("/api/v1/forecast/runs/" + id + "/recalibrate");
        assertThat(calibrated.get("status").asText()).isEqualTo("RECALIBRATED");
        assertThat(calibrated.get("mape").decimalValue()).isEqualByComparingTo("33.3333");
        assertThat(calibrated.get("items").get(0).get("actualQty").decimalValue())
                .isEqualByComparingTo("150.0000");
        assertThat(calibrated.get("items").get(0).get("absError").decimalValue())
                .isEqualByComparingTo("50.0000");
        assertThat(calibrated.get("items").get(1).get("actualQty").decimalValue())
                .isEqualByComparingTo("0.0000");
        assertThat(calibrated.get("items").get(1).get("absError").decimalValue())
                .isEqualByComparingTo("200.0000");
    }

    @Test
    @DisplayName("创建参数非法（未知维度）返回 400")
    void invalidCreateReturns400() {
        String bad = "{\"dimensionType\":\"REGION\",\"granularity\":\"MONTH\","
                + "\"lookbackPeriods\":3,\"horizonPeriods\":2,\"confidencePct\":90}";
        ResponseEntity<String> resp = rest.exchange("/api/v1/forecast/runs", HttpMethod.POST,
                new HttpEntity<>(bad, authHeaders()), String.class);
        assertThat(resp.getStatusCode().value()).as("body=%s", resp.getBody()).isEqualTo(400);
    }

    @Test
    @DisplayName("无 token 访问预测端点返回 401")
    void unauthenticatedRequestsRejected() {
        HttpHeaders noAuth = new HttpHeaders();
        noAuth.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> getResp = rest.exchange("/api/v1/forecast/runs", HttpMethod.GET,
                new HttpEntity<>(noAuth), String.class);
        assertThat(getResp.getStatusCode().value()).isEqualTo(401);
        ResponseEntity<String> postResp = rest.exchange("/api/v1/forecast/runs", HttpMethod.POST,
                new HttpEntity<>("{}", noAuth), String.class);
        assertThat(postResp.getStatusCode().value()).isEqualTo(401);
    }

    // ---------------------------------------------------------------- helpers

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

    private JsonNode postOk(String path) throws Exception {
        ResponseEntity<String> resp = rest.exchange(path, HttpMethod.POST,
                new HttpEntity<>("", authHeaders()), String.class);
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

    private void seedOrder(String tag, String weightKg, LocalDateTime createdAt) {
        jdbc.update("INSERT INTO t_order (tenant_id, order_no, business_type, customer_id, "
                        + "trade_direction, incoterms, service_type, origin_port_id, dest_port_id, "
                        + "total_weight_kg, order_status, created_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                TENANT, ORDER_PREFIX + tag, "OCEAN_FCL", CUST_A, "EXPORT", "FOB", "D2D",
                ORIGIN, DEST, new BigDecimal(weightKg), "CONFIRMED", createdAt);
    }

    private void cleanup() {
        jdbc.update("DELETE FROM t_forecast_item WHERE run_id IN "
                + "(SELECT id FROM t_forecast_run WHERE tenant_id=?)", TENANT);
        jdbc.update("DELETE FROM t_forecast_run WHERE tenant_id=?", TENANT);
        jdbc.update("DELETE FROM t_order WHERE order_no LIKE CONCAT(?, '%')", ORDER_PREFIX);
    }
}
