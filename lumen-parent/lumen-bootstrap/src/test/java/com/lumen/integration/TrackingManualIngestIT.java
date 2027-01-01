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
 * 4.62 — 跟踪事件手工入站管理端 API IT：
 * - POST /tracking/events（省略 sourceType → MANUAL 落库、PUBLISHED、列表/详情可见）；
 * - 同 requestId 重放幂等返回同一条；
 * - 30 分钟容差内同 businessKey 不同 requestId → DISCARDED / DUPLICATE_WITHIN_TOLERANCE；
 * - 缺 rawType 400(26001)、无 token 401。
 */
@DisplayName("Tracking Manual Ingest API IT (4.62)")
class TrackingManualIngestIT extends IntegrationBase {

    private static final long ORDER_ID = 994_101L;
    private static final String REQ_PREFIX = "4.62-MANUAL-" + UUID.randomUUID().toString().substring(0, 8);

    @Autowired private ObjectMapper om;
    @Autowired private JdbcTemplate jdbc;

    private String token;

    @BeforeEach
    void setUp() {
        login();
        cleanup();
    }

    @AfterEach
    void tearDown() {
        cleanup();
    }

    @Test
    @DisplayName("手工入站 → MANUAL/PUBLISHED → 列表与详情可见；同 requestId 重放幂等")
    void manualIngest_publishesAndIsIdempotent() throws Exception {
        String reqId = REQ_PREFIX + "-1";
        JsonNode event = postOk("/api/v1/tracking/events",
                "{\"requestId\":\"" + reqId + "\",\"orderId\":" + ORDER_ID + ","
                        + "\"rawType\":\"IN_TRANSIT\",\"eventTime\":\"2027-01-01T10:00:00\","
                        + "\"description\":\"线下节点补录\",\"containerNo\":\"MSKU462\"}");
        long id = event.get("id").asLong();
        assertThat(event.get("eventNo").asText()).startsWith("TRK");
        assertThat(event.get("orderId").asLong()).isEqualTo(ORDER_ID);
        assertThat(event.get("rawType").asText()).isEqualTo("IN_TRANSIT");
        assertThat(event.get("eventType").asText()).isEqualTo("IN_TRANSIT");
        assertThat(event.get("pipelineStatus").asText()).isEqualTo("PUBLISHED");

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT source_type, container_no, description, pipeline_status "
                        + "FROM t_tracking_event WHERE id=?", id);
        assertThat(row.get("source_type")).isEqualTo("MANUAL");
        assertThat(row.get("container_no")).isEqualTo("MSKU462");
        assertThat(row.get("description")).isEqualTo("线下节点补录");
        assertThat(row.get("pipeline_status")).isEqualTo("PUBLISHED");

        JsonNode list = getOk("/api/v1/tracking/events?orderId=" + ORDER_ID + "&pipelineStatus=PUBLISHED");
        assertThat(list.isArray()).isTrue();
        boolean found = false;
        for (JsonNode n : list) {
            if (n.get("id").asLong() == id) found = true;
        }
        assertThat(found).as("手工入站事件应出现在列表").isTrue();
        JsonNode detail = getOk("/api/v1/tracking/events/" + id);
        assertThat(detail.get("id").asLong()).isEqualTo(id);
        assertThat(detail.get("description").asText()).isEqualTo("线下节点补录");

        // 同 requestId 重放：返回同一条，不新增行
        JsonNode replay = postOk("/api/v1/tracking/events",
                "{\"requestId\":\"" + reqId + "\",\"orderId\":" + ORDER_ID + ","
                        + "\"rawType\":\"IN_TRANSIT\",\"eventTime\":\"2027-01-01T10:05:00\","
                        + "\"description\":\"重复提交\"}");
        assertThat(replay.get("id").asLong()).isEqualTo(id);
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_tracking_event WHERE request_id=?", Integer.class, reqId);
        assertThat(count).isEqualTo(1);
    }

    @Test
    @DisplayName("30 分钟容差内同 businessKey 再次入站 → DISCARDED / DUPLICATE_WITHIN_TOLERANCE")
    void duplicateWithinTolerance_isDiscarded() throws Exception {
        JsonNode first = postOk("/api/v1/tracking/events",
                "{\"requestId\":\"" + REQ_PREFIX + "-2\",\"orderId\":" + ORDER_ID + ","
                        + "\"rawType\":\"SHIPPED\",\"eventTime\":\"2027-01-01T08:00:00\","
                        + "\"description\":\"已装船\"}");
        assertThat(first.get("pipelineStatus").asText()).isEqualTo("PUBLISHED");

        JsonNode second = postOk("/api/v1/tracking/events",
                "{\"requestId\":\"" + REQ_PREFIX + "-3\",\"orderId\":" + ORDER_ID + ","
                        + "\"rawType\":\"SHIPPED\",\"eventTime\":\"2027-01-01T08:10:00\","
                        + "\"description\":\"重复推送\"}");
        assertThat(second.get("pipelineStatus").asText()).isEqualTo("DISCARDED");
        assertThat(second.get("discardedReason").asText()).isEqualTo("DUPLICATE_WITHIN_TOLERANCE");
    }

    @Test
    @DisplayName("参数校验：缺 rawType → 400(26001)；无 token → 401")
    void validationAndAuth() throws Exception {
        expectError(HttpMethod.POST, "/api/v1/tracking/events",
                "{\"requestId\":\"" + REQ_PREFIX + "-4\",\"orderId\":" + ORDER_ID
                        + ",\"eventTime\":\"2027-01-01T10:00:00\"}", 400, 26001);

        HttpHeaders noAuth = new HttpHeaders();
        noAuth.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> r1 = rest.exchange("/api/v1/tracking/events", HttpMethod.POST,
                new HttpEntity<>("{\"requestId\":\"x\",\"orderId\":" + ORDER_ID
                        + ",\"rawType\":\"IN_TRANSIT\",\"eventTime\":\"2027-01-01T10:00:00\"}", noAuth),
                String.class);
        assertThat(r1.getStatusCode().value()).isEqualTo(401);
        ResponseEntity<String> r2 = rest.exchange("/api/v1/tracking/events?orderId=" + ORDER_ID,
                HttpMethod.GET, new HttpEntity<>(noAuth), String.class);
        assertThat(r2.getStatusCode().value()).isEqualTo(401);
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
        jdbc.update("DELETE FROM t_event_outbox WHERE (aggregate_type='TRACKING' AND aggregate_id IN "
                + "(SELECT CAST(id AS CHAR) FROM t_tracking_event WHERE order_id=? OR request_id LIKE ?)) "
                + "OR (aggregate_type='MILESTONE' AND aggregate_id IN "
                + "(SELECT CAST(id AS CHAR) FROM t_milestone_instance WHERE order_id=?))",
                ORDER_ID, REQ_PREFIX + "%", ORDER_ID);
        jdbc.update("DELETE FROM t_milestone_instance WHERE order_id=?", ORDER_ID);
        jdbc.update("DELETE FROM t_exception_event WHERE order_id=?", ORDER_ID);
        jdbc.update("DELETE FROM t_tracking_event WHERE order_id=? OR request_id LIKE ?",
                ORDER_ID, REQ_PREFIX + "%");
    }
}
