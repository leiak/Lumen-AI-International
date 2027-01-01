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

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 4.63 — 分润结算单 API IT：
 * create → confirm → pay 全链路（STL 单号/合计勾稽/明细行/状态字段）；
 * 守卫（空 409/34013、PAID 取消 409/34012、pay 无凭证 400/34001、重复创建排除已结算明细→409、
 * cancel 释放后可重结算）；未认证 401。
 *
 * <p>前置：用 JdbcTemplate 直插一张 COMPLETED 快照 + 一条 CARRIER 分润明细（绕过核算，
 * 聚焦结算闭环本身）。
 */
@DisplayName("Profit Settlement API IT (4.63)")
class ProfitSettlementApiIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final String RUN = UUID.randomUUID().toString().substring(0, 8);
    private static final String SNAPSHOT_NO = "PFT-IT463-" + RUN + "-0001";

    @Autowired private ObjectMapper om;
    @Autowired private JdbcTemplate jdbc;

    private String token;

    @BeforeEach
    void setUp() throws Exception {
        login();
        cleanup();
        seedSnapshotAndShareItem();
    }

    @AfterEach
    void tearDown() {
        cleanup();
    }

    @Test
    @DisplayName("全链路：create → confirm → pay（STL 单号、合计勾稽、状态字段）")
    void fullFlow_closesSettlementLoop() throws Exception {
        JsonNode created = postOk("/api/v1/profit/settlements",
                "{\"partnerType\":\"CARRIER\",\"partnerId\":3}");
        long id = created.get("id").asLong();
        assertThat(created.get("settlementNo").asText()).startsWith("STL");
        assertThat(created.get("status").asText()).isEqualTo("DRAFT");
        assertThat(created.get("shareTotal").decimalValue())
                .isEqualByComparingTo("150.0000");
        assertThat(created.get("snapshotCount").asInt()).isEqualTo(1);
        assertThat(created.get("currencyCode").asText()).isEqualTo("CNY");

        JsonNode detail = getOk("/api/v1/profit/settlements/" + id);
        assertThat(detail.get("lines")).hasSize(1);
        JsonNode line = detail.get("lines").get(0);
        assertThat(line.get("shareItemId").asLong()).isPositive();
        assertThat(line.get("snapshotNo").asText()).isEqualTo(SNAPSHOT_NO);
        assertThat(line.get("shareAmount").decimalValue()).isEqualByComparingTo("150.0000");

        JsonNode confirmed = postOk("/api/v1/profit/settlements/" + id + "/confirm", "{}");
        assertThat(confirmed.get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(confirmed.get("confirmedAt").asText()).isNotBlank();
        assertThat(confirmed.get("confirmedBy").asLong()).isEqualTo(1L);

        // pay 无凭证 → 400(34001)
        expectError(HttpMethod.POST, "/api/v1/profit/settlements/" + id + "/pay",
                "{}", 400, 34001);

        JsonNode paid = postOk("/api/v1/profit/settlements/" + id + "/pay",
                "{\"paymentRef\":\"BK-" + RUN + "\"}");
        assertThat(paid.get("status").asText()).isEqualTo("PAID");
        assertThat(paid.get("paymentRef").asText()).isEqualTo("BK-" + RUN);
        assertThat(paid.get("paidAt").asText()).isNotBlank();

        // PAID 不可取消 → 409(34012)
        expectError(HttpMethod.POST, "/api/v1/profit/settlements/" + id + "/cancel",
                "{\"reason\":\"x\"}", 409, 34012);
    }

    @Test
    @DisplayName("守卫：cancel 释放后可重结算、已占用明细排除→409、非法 partnerType 400、404")
    void guards_exclusionAndRelease() throws Exception {
        // 第一张：create → confirm → cancel（释放明细）
        JsonNode first = postOk("/api/v1/profit/settlements",
                "{\"partnerType\":\"CARRIER\",\"partnerId\":3}");
        long firstId = first.get("id").asLong();
        postOk("/api/v1/profit/settlements/" + firstId + "/confirm", "{}");
        JsonNode cancelled = postOk("/api/v1/profit/settlements/" + firstId + "/cancel",
                "{\"reason\":\"金额有误\"}");
        assertThat(cancelled.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(cancelled.get("cancelReason").asText()).isEqualTo("金额有误");

        // 释放后可重结算同一明细
        JsonNode second = postOk("/api/v1/profit/settlements",
                "{\"partnerType\":\"CARRIER\",\"partnerId\":3}");
        assertThat(second.get("status").asText()).isEqualTo("DRAFT");
        long secondId = second.get("id").asLong();

        // 第二张明细已占用（未取消）→ 再建一张 409(34013)
        expectError(HttpMethod.POST, "/api/v1/profit/settlements",
                "{\"partnerType\":\"CARRIER\",\"partnerId\":3}", 409, 34013);

        // 取消第二张后可再次结算
        postOk("/api/v1/profit/settlements/" + secondId + "/cancel", "{\"reason\":\"重复测试\"}");
        JsonNode third = postOk("/api/v1/profit/settlements",
                "{\"partnerType\":\"CARRIER\",\"partnerId\":3}");
        assertThat(third.get("status").asText()).isEqualTo("DRAFT");

        // 无 COMPLETED 快照的合作方 → 409(34013)
        expectError(HttpMethod.POST, "/api/v1/profit/settlements",
                "{\"partnerType\":\"SALES\",\"partnerId\":99}", 409, 34013);

        // partnerType 非法 → 400(34001)
        expectError(HttpMethod.POST, "/api/v1/profit/settlements",
                "{\"partnerType\":\"AGENT\",\"partnerId\":3}", 400, 34001);

        // 详情 404(34011)
        expectError(HttpMethod.GET, "/api/v1/profit/settlements/999999999", null, 404, 34011);
    }

    @Test
    @DisplayName("无 token 访问结算端点 401")
    void unauthenticated401() {
        HttpHeaders noAuth = new HttpHeaders();
        noAuth.setContentType(MediaType.APPLICATION_JSON);
        for (Map.Entry<HttpMethod, String> e : List.of(
                Map.entry(HttpMethod.GET, "/api/v1/profit/settlements"),
                Map.entry(HttpMethod.GET, "/api/v1/profit/settlements/1"),
                Map.entry(HttpMethod.POST, "/api/v1/profit/settlements"))) {
            ResponseEntity<String> r = rest.exchange(e.getValue(), e.getKey(),
                    new HttpEntity<>("{}", noAuth), String.class);
            assertThat(r.getStatusCode().value()).as(e.getValue()).isEqualTo(401);
        }
    }

    // ---------------------------------------------------------------- helpers

    private void seedSnapshotAndShareItem() {
        jdbc.update("INSERT INTO t_order_profit_snapshot "
                        + "(tenant_id, snapshot_no, order_id, snapshot_version, basis, status, "
                        + "revenue_amount, cost_amount, gross_profit, gross_margin_pct, share_total, "
                        + "currency_code, created_at, updated_at, deleted, version) "
                        + "VALUES (?, ?, 11, 99, 'EQUAL', 'COMPLETED', 1000.0000, 400.0000, "
                        + "600.0000, 60.0000, 150.0000, 'CNY', NOW(3), NOW(3), 0, 1)",
                TENANT, SNAPSHOT_NO);
        jdbc.update("INSERT INTO t_profit_share_item "
                        + "(tenant_id, snapshot_id, rule_id, partner_type, partner_id, share_base, "
                        + "share_rate, share_amount, created_at, updated_at, deleted, version) "
                        + "SELECT tenant_id, id, 7, 'CARRIER', 3, 600.0000, 0.250000, 150.0000, "
                        + "NOW(3), NOW(3), 0, 1 FROM t_order_profit_snapshot "
                        + "WHERE tenant_id=? AND snapshot_no=?",
                TENANT, SNAPSHOT_NO);
    }

    private void cleanup() {
        // 结算行 / 分润明细按 RUN 快照号关联；结算头按空行清理
        jdbc.update("DELETE FROM t_profit_settlement_line WHERE tenant_id=1 AND snapshot_no=?",
                SNAPSHOT_NO);
        jdbc.update("DELETE si FROM t_profit_share_item si "
                + "JOIN t_order_profit_snapshot s ON si.snapshot_id=s.id "
                + "WHERE s.tenant_id=1 AND s.snapshot_no=?", SNAPSHOT_NO);
        jdbc.update("DELETE FROM t_order_profit_snapshot WHERE tenant_id=1 AND snapshot_no=?",
                SNAPSHOT_NO);
        jdbc.update("DELETE sl FROM t_profit_settlement sl "
                + "WHERE sl.tenant_id=1 AND NOT EXISTS (SELECT 1 FROM t_profit_settlement_line l "
                + "WHERE l.settlement_id=sl.id AND l.deleted=0)");
        jdbc.update("DELETE FROM t_event_outbox WHERE aggregate_type='PROFIT_SETTLEMENT'");
    }

    private void login() {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        String loginBody = "{\"tenantId\":1,\"username\":\"admin\",\"password\":\"admin123\"}";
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
                new HttpEntity<>(body == null ? null : body, authHeaders()), String.class);
        assertThat(resp.getStatusCode().value())
                .as("%s 应 %d，实际 %d 响应: %s", path, status, resp.getStatusCode().value(), resp.getBody())
                .isEqualTo(status);
        assertThat(om.readTree(resp.getBody()).get("code").asInt())
                .as("%s 错误码", path).isEqualTo(code);
    }
}
