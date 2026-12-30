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
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 4.56 — 分润与成本分摊 HTTP API IT：admin 登录 → 成本行/规则/快照全流程 + 非法参数 400 + 无 token 401.
 */
@DisplayName("Profit API IT (4.56)")
class ProfitApiIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final long CUST_A = 956311L;
    private static final long ORIGIN = 956411L;
    private static final long DEST = 956412L;
    private static final String RUN = UUID.randomUUID().toString().substring(0, 8);
    private static final String ORDER_PREFIX = "PFT-API-" + RUN + "-";
    private static final String RULE_PREFIX = "PFT-API-" + RUN + "-";

    @Autowired private ObjectMapper om;
    @Autowired private JdbcTemplate jdbc;

    private String token;
    private long baselineOutboxId;

    @BeforeEach
    void setUp() throws Exception {
        login();
        cleanup();
        Long max = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM t_event_outbox", Long.class);
        baselineOutboxId = max == null ? 0L : max;
    }

    @AfterEach
    void tearDown() {
        cleanup();
        jdbc.update("DELETE FROM t_event_outbox WHERE id > ?", baselineOutboxId);
    }

    @Test
    @DisplayName("分润 API：成本行录入/列表 → 规则新建/列表/停用 → 快照创建/compute/详情")
    void profitApiFlow() throws Exception {
        long orderId = seedOrder("1", 77L);
        long[] segs = seedSegments(orderId, 501L, 502L);
        seedAccrual(orderId, "1000.00", "OPEN");

        String costBody = "{\"orderId\":" + orderId + ",\"segmentId\":" + segs[0]
                + ",\"costType\":\"FREIGHT\",\"amount\":100,\"currencyCode\":\"CNY\","
                + "\"exchangeRate\":1,\"remark\":\"API 成本\"}";
        JsonNode cost = expectOk("/api/v1/profit/cost-items", rest.exchange(
                "/api/v1/profit/cost-items", HttpMethod.POST,
                new HttpEntity<>(costBody, authHeaders()), String.class));
        assertThat(cost.get("costNo").asText()).startsWith("CST");
        assertThat(cost.get("costType").asText()).isEqualTo("FREIGHT");
        assertThat(cost.get("segmentId").asLong()).isEqualTo(segs[0]);
        assertThat(cost.get("baseAmount").decimalValue()).isEqualByComparingTo("100.0000");
        long costId = cost.get("id").asLong();

        JsonNode costPage = getOk("/api/v1/profit/cost-items?orderId=" + orderId
                + "&pageNum=1&pageSize=10");
        boolean costFound = false;
        for (JsonNode rec : costPage.get("records")) {
            if (rec.get("id").asLong() == costId) {
                costFound = true;
            }
        }
        assertThat(costFound).as("成本行列表应包含新建成本行").isTrue();
        assertThat(costPage.get("total").asLong()).isGreaterThanOrEqualTo(1);

        String ruleBody = "{\"ruleName\":\"" + RULE_PREFIX + "S1\",\"partnerType\":\"SALES\","
                + "\"partnerId\":77,\"shareRate\":0.1,\"remark\":\"API 规则\"}";
        JsonNode rule = expectOk("/api/v1/profit/share-rules", rest.exchange(
                "/api/v1/profit/share-rules", HttpMethod.POST,
                new HttpEntity<>(ruleBody, authHeaders()), String.class));
        assertThat(rule.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(rule.get("partnerType").asText()).isEqualTo("SALES");
        assertThat(rule.get("shareRate").decimalValue()).isEqualByComparingTo("0.100000");
        long ruleId = rule.get("id").asLong();

        JsonNode rulePage = getOk("/api/v1/profit/share-rules?keyword=" + RULE_PREFIX + "S1");
        boolean ruleFound = false;
        for (JsonNode rec : rulePage.get("records")) {
            if (rec.get("id").asLong() == ruleId) {
                ruleFound = true;
            }
        }
        assertThat(ruleFound).as("规则列表应包含新建规则").isTrue();

        JsonNode disabled = postOk("/api/v1/profit/share-rules/" + ruleId + "/disable", "");
        assertThat(disabled.get("status").asText()).isEqualTo("DISABLED");

        String snapBody = "{\"orderId\":" + orderId + ",\"basis\":\"EQUAL\",\"remark\":\"API 快照\"}";
        JsonNode snapshot = expectOk("/api/v1/profit/snapshots", rest.exchange(
                "/api/v1/profit/snapshots", HttpMethod.POST,
                new HttpEntity<>(snapBody, authHeaders()), String.class));
        assertThat(snapshot.get("status").asText()).isEqualTo("PENDING");
        assertThat(snapshot.get("snapshotNo").asText()).startsWith("PFT");
        assertThat(snapshot.get("snapshotVersion").asInt()).isEqualTo(1);
        assertThat(snapshot.get("basis").asText()).isEqualTo("EQUAL");
        assertThat(snapshot.get("orderId").asLong()).isEqualTo(orderId);
        long snapId = snapshot.get("id").asLong();

        JsonNode done = postOk("/api/v1/profit/snapshots/" + snapId + "/compute", "");
        assertThat(done.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(done.get("revenueAmount").decimalValue()).isEqualByComparingTo("1000.0000");
        assertThat(done.get("costAmount").decimalValue()).isEqualByComparingTo("100.0000");
        assertThat(done.get("grossProfit").decimalValue()).isEqualByComparingTo("900.0000");
        assertThat(done.get("grossMarginPct").decimalValue()).isEqualByComparingTo("90.0000");
        assertThat(done.get("shareTotal").decimalValue()).isEqualByComparingTo("0.0000");
        assertThat(done.get("retainedProfit").decimalValue()).isEqualByComparingTo("900.0000");
        assertThat(done.get("allocationItems")).hasSize(2);
        assertThat(done.get("shareItems")).isEmpty();
        JsonNode a1 = done.get("allocationItems").get(0);
        assertThat(a1.get("segmentId").asLong()).isEqualTo(segs[0]);
        assertThat(a1.get("revenueAllocated").decimalValue()).isEqualByComparingTo("500.0000");
        assertThat(a1.get("directCost").decimalValue()).isEqualByComparingTo("100.0000");
        assertThat(a1.get("sharedCost").decimalValue()).isEqualByComparingTo("0.0000");
        assertThat(a1.get("costAllocated").decimalValue()).isEqualByComparingTo("100.0000");
        assertThat(a1.get("grossProfit").decimalValue()).isEqualByComparingTo("400.0000");
        JsonNode a2 = done.get("allocationItems").get(1);
        assertThat(a2.get("segmentId").asLong()).isEqualTo(segs[1]);
        assertThat(a2.get("grossProfit").decimalValue()).isEqualByComparingTo("500.0000");

        JsonNode detail = getOk("/api/v1/profit/snapshots/" + snapId);
        assertThat(detail.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(detail.get("allocationItems")).hasSize(2);
        assertThat(detail.get("shareItems")).isEmpty();
        assertThat(detail.get("retainedProfit").decimalValue()).isEqualByComparingTo("900.0000");

        JsonNode snapPage = getOk("/api/v1/profit/snapshots?orderId=" + orderId
                + "&pageNum=1&pageSize=10");
        boolean snapFound = false;
        for (JsonNode rec : snapPage.get("records")) {
            if (rec.get("id").asLong() == snapId) {
                snapFound = true;
                assertThat(rec.get("allocationItems").isNull()).isTrue();
            }
        }
        assertThat(snapFound).as("快照列表应包含新建快照").isTrue();
    }

    @Test
    @DisplayName("非法参数（未知基线 / 比例越界）返回 400")
    void invalidRequestsReturn400() {
        String badSnap = "{\"orderId\":1,\"basis\":\"NOPE\"}";
        ResponseEntity<String> r1 = rest.exchange("/api/v1/profit/snapshots", HttpMethod.POST,
                new HttpEntity<>(badSnap, authHeaders()), String.class);
        assertThat(r1.getStatusCode().value()).as("body=%s", r1.getBody()).isEqualTo(400);

        String badRule = "{\"ruleName\":\"" + RULE_PREFIX + "BAD\",\"partnerType\":\"SALES\","
                + "\"partnerId\":77,\"shareRate\":1.5}";
        ResponseEntity<String> r2 = rest.exchange("/api/v1/profit/share-rules", HttpMethod.POST,
                new HttpEntity<>(badRule, authHeaders()), String.class);
        assertThat(r2.getStatusCode().value()).as("body=%s", r2.getBody()).isEqualTo(400);

        String badCost = "{\"orderId\":1,\"costType\":\"FREIGHT\",\"amount\":0}";
        ResponseEntity<String> r3 = rest.exchange("/api/v1/profit/cost-items", HttpMethod.POST,
                new HttpEntity<>(badCost, authHeaders()), String.class);
        assertThat(r3.getStatusCode().value()).as("body=%s", r3.getBody()).isEqualTo(400);
    }

    @Test
    @DisplayName("无 token 访问利润端点返回 401")
    void unauthenticatedRequestsRejected() {
        HttpHeaders noAuth = new HttpHeaders();
        noAuth.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> getCost = rest.exchange("/api/v1/profit/cost-items", HttpMethod.GET,
                new HttpEntity<>(noAuth), String.class);
        assertThat(getCost.getStatusCode().value()).isEqualTo(401);
        ResponseEntity<String> getSnap = rest.exchange("/api/v1/profit/snapshots", HttpMethod.GET,
                new HttpEntity<>(noAuth), String.class);
        assertThat(getSnap.getStatusCode().value()).isEqualTo(401);
        ResponseEntity<String> postRule = rest.exchange("/api/v1/profit/share-rules", HttpMethod.POST,
                new HttpEntity<>("{}", noAuth), String.class);
        assertThat(postRule.getStatusCode().value()).isEqualTo(401);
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

    private long seedOrder(String tag, long salesId) {
        String orderNo = ORDER_PREFIX + tag;
        jdbc.update("INSERT INTO t_order (tenant_id, order_no, business_type, customer_id, sales_id, "
                        + "trade_direction, incoterms, service_type, origin_port_id, dest_port_id, "
                        + "total_weight_kg, settlement_currency, order_status, created_at) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,NOW(3))",
                TENANT, orderNo, "OCEAN_FCL", CUST_A, salesId, "EXPORT", "FOB", "D2D",
                ORIGIN, DEST, new BigDecimal("100.000"), "CNY", "CONFIRMED");
        Long id = jdbc.queryForObject("SELECT id FROM t_order WHERE order_no=?", Long.class, orderNo);
        assertThat(id).isNotNull();
        return id;
    }

    private long[] seedSegments(long orderId, long carrier1, long carrier2) {
        Long max = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM t_order_segment", Long.class);
        long id1 = (max == null ? 0L : max) + 1;
        long id2 = id1 + 1;
        jdbc.update("INSERT INTO t_order_segment (id, tenant_id, order_id, segment_no, segment_no_label, "
                        + "segment_mode, carrier_id, segment_status, remark) "
                        + "VALUES (?,?,?,?,?,?,?,?,?)",
                id1, TENANT, orderId, 1, "SEG-1", "SEA", carrier1, "IN_TRANSIT", "海运段");
        jdbc.update("INSERT INTO t_order_segment (id, tenant_id, order_id, segment_no, segment_no_label, "
                        + "segment_mode, carrier_id, segment_status, remark) "
                        + "VALUES (?,?,?,?,?,?,?,?,?)",
                id2, TENANT, orderId, 2, "SEG-2", "AIR", carrier2, "PENDING", "空运段");
        return new long[]{id1, id2};
    }

    private void seedAccrual(long orderId, String netAmount, String status) {
        jdbc.update("INSERT INTO t_billing_accrual (tenant_id, source_event_id, business_type, business_id, "
                        + "rule_id, direction, counterparty_id, gross_amount, tax_amount, net_amount, currency, "
                        + "status, payload_json, error_msg, created_at, updated_at, deleted, version) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,NOW(3),NOW(3),0,0)",
                TENANT, "PFT-API-ACCRUAL-" + UUID.randomUUID(), "ORDER", orderId, 0L, "RECEIVABLE", CUST_A,
                new BigDecimal(netAmount), BigDecimal.ZERO, new BigDecimal(netAmount), "CNY", status,
                null, null);
    }

    private void cleanup() {
        String ordersSub = "SELECT id FROM t_order WHERE order_no LIKE CONCAT(?, '%')";
        jdbc.update("DELETE FROM t_profit_share_item WHERE snapshot_id IN "
                + "(SELECT id FROM t_order_profit_snapshot WHERE order_id IN (" + ordersSub + "))",
                ORDER_PREFIX);
        jdbc.update("DELETE FROM t_profit_allocation_item WHERE snapshot_id IN "
                + "(SELECT id FROM t_order_profit_snapshot WHERE order_id IN (" + ordersSub + "))",
                ORDER_PREFIX);
        jdbc.update("DELETE FROM t_order_profit_snapshot WHERE order_id IN (" + ordersSub + ")",
                ORDER_PREFIX);
        jdbc.update("DELETE FROM t_order_cost_item WHERE order_id IN (" + ordersSub + ")", ORDER_PREFIX);
        jdbc.update("DELETE FROM t_profit_share_rule WHERE rule_name LIKE CONCAT(?, '%')", RULE_PREFIX);
        jdbc.update("DELETE FROM t_order_segment WHERE order_id IN (" + ordersSub + ")", ORDER_PREFIX);
        jdbc.update("DELETE FROM t_billing_accrual WHERE tenant_id=? AND business_type='ORDER' "
                + "AND business_id IN (" + ordersSub + ")", TENANT, ORDER_PREFIX);
        jdbc.update("DELETE FROM t_order WHERE order_no LIKE CONCAT(?, '%')", ORDER_PREFIX);
    }
}
