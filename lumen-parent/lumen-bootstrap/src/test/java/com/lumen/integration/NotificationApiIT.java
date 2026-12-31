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
 * 4.57 — 通知消息中心/退订管理管理端 API IT：列表/详情、DEAD 重试成功、状态非法 409、退订恢复、无 token 401.
 */
@DisplayName("Notification API IT (4.57)")
class NotificationApiIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final String RUN = UUID.randomUUID().toString().substring(0, 8);
    private static final String EMAIL = "ntf-api-" + RUN + "@example.com";
    private static final String PHONE = "138" + String.format("%08d", Math.abs(RUN.hashCode()) % 100_000_000);
    private static final String MSG_PREFIX = "NTF-API-" + RUN + "-";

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
    @DisplayName("消息列表筛选 + 详情：按 keyword/status/channel/templateCode 命中种子行，字段完整")
    void messageListAndDetail() throws Exception {
        long sentId = seedMessage("S1", "IN_APP", "user:957101", "SENT", 0, null,
                "站内主题", "站内正文");
        long deadId = seedMessage("D1", "EMAIL", EMAIL, "DEAD", 3, "smtp 550 previous failure",
                "委托单 NTF-API 状态更新：CONFIRMED", "委托单正文");

        JsonNode page = getOk("/api/v1/notification/messages?pageNum=1&pageSize=10&keyword=" + EMAIL);
        assertThat(page.get("total").asLong()).isEqualTo(1);
        JsonNode rec = page.get("records").get(0);
        assertThat(rec.get("id").asLong()).isEqualTo(deadId);
        assertThat(rec.get("status").asText()).isEqualTo("DEAD");
        assertThat(rec.get("channel").asText()).isEqualTo("EMAIL");
        assertThat(rec.get("templateCode").asText()).isEqualTo("ORDER_STATUS");

        JsonNode filtered = getOk("/api/v1/notification/messages?pageNum=1&pageSize=10"
                + "&status=DEAD&channel=EMAIL&templateCode=ORDER_STATUS&keyword=" + EMAIL);
        assertThat(filtered.get("records")).hasSize(1);
        assertThat(filtered.get("records").get(0).get("id").asLong()).isEqualTo(deadId);

        JsonNode sentPage = getOk("/api/v1/notification/messages?pageNum=1&pageSize=10&keyword=" + MSG_PREFIX + "S1");
        assertThat(sentPage.get("records")).hasSize(1);
        assertThat(sentPage.get("records").get(0).get("id").asLong()).isEqualTo(sentId);

        JsonNode detail = getOk("/api/v1/notification/messages/" + deadId);
        assertThat(detail.get("id").asLong()).isEqualTo(deadId);
        assertThat(detail.get("messageNo").asText()).isEqualTo(MSG_PREFIX + "D1");
        assertThat(detail.get("status").asText()).isEqualTo("DEAD");
        assertThat(detail.get("retryCount").asInt()).isEqualTo(3);
        assertThat(detail.get("maxRetry").asInt()).isEqualTo(3);
        assertThat(detail.get("receiverAddr").asText()).isEqualTo(EMAIL);
        assertThat(detail.get("lastError").asText()).isEqualTo("smtp 550 previous failure");
        assertThat(detail.get("subject").asText()).isEqualTo("委托单 NTF-API 状态更新：CONFIRMED");
        assertThat(detail.get("locale").asText()).isEqualTo("zh-CN");
        assertThat(detail.get("createdAt").isNull()).isFalse();

        ResponseEntity<String> missing = rest.exchange("/api/v1/notification/messages/999999999",
                HttpMethod.GET, new HttpEntity<>(authHeaders()), String.class);
        assertThat(missing.getStatusCode().value()).isEqualTo(404);
        assertThat(om.readTree(missing.getBody()).get("code").asInt()).isEqualTo(13003);
    }

    @Test
    @DisplayName("DEAD 消息手工重试 → SENT（retryCount 归零/lastError 清空）；SENT 再重试 409；不存在 404")
    void deadMessageRetrySucceeds() throws Exception {
        long deadId = seedMessage("D2", "EMAIL", EMAIL, "DEAD", 3, "smtp 550 previous failure",
                "委托单重试主题", "委托单重试正文");

        ResponseEntity<String> retryResp = rest.exchange(
                "/api/v1/notification/messages/" + deadId + "/retry", HttpMethod.POST,
                new HttpEntity<>("", authHeaders()), String.class);
        JsonNode retried = expectOk("/messages/{id}/retry", retryResp);
        assertThat(retried.get("status").asText()).isEqualTo("SENT");
        assertThat(retried.get("retryCount").asInt()).isZero();
        assertThat(retried.get("lastError").isNull()).isTrue();
        assertThat(retried.get("sentAt").isNull()).isFalse();
        assertThat(retried.get("subject").asText()).isEqualTo("委托单重试主题");

        Map<String, Object> db = jdbc.queryForMap(
                "SELECT status AS status, retry_count AS retry_count, last_error AS last_error, "
                        + "sent_at AS sent_at FROM t_notification_message WHERE id=?", deadId);
        assertThat(db.get("status")).isEqualTo("SENT");
        assertThat(((Number) db.get("retry_count")).intValue()).isZero();
        assertThat(db.get("last_error")).isNull();
        assertThat(db.get("sent_at")).isNotNull();

        // SENT 状态再重试 → 409 / 13004
        ResponseEntity<String> again = rest.exchange(
                "/api/v1/notification/messages/" + deadId + "/retry", HttpMethod.POST,
                new HttpEntity<>("", authHeaders()), String.class);
        assertThat(again.getStatusCode().value()).isEqualTo(409);
        assertThat(om.readTree(again.getBody()).get("code").asInt()).isEqualTo(13004);

        // 不存在 → 404 / 13003
        ResponseEntity<String> missing = rest.exchange(
                "/api/v1/notification/messages/999999999/retry", HttpMethod.POST,
                new HttpEntity<>("", authHeaders()), String.class);
        assertThat(missing.getStatusCode().value()).isEqualTo(404);
        assertThat(om.readTree(missing.getBody()).get("code").asInt()).isEqualTo(13003);
    }

    @Test
    @DisplayName("退订列表/恢复订阅（物理删、再删 404）+ 无 token 401")
    void unsubscribeListAndRestore() throws Exception {
        jdbc.update("INSERT INTO t_notification_unsubscribe (tenant_id, channel, receiver_addr, reason) "
                + "VALUES (?, 'EMAIL', ?, '不想收邮件')", TENANT, EMAIL);
        Long unsubId = jdbc.queryForObject(
                "SELECT id FROM t_notification_unsubscribe WHERE tenant_id=? AND channel='EMAIL' AND receiver_addr=?",
                Long.class, TENANT, EMAIL);
        assertThat(unsubId).isNotNull();

        JsonNode page = getOk("/api/v1/notification/unsubscribes?pageNum=1&pageSize=10&channel=EMAIL&keyword=" + EMAIL);
        assertThat(page.get("total").asLong()).isEqualTo(1);
        JsonNode rec = page.get("records").get(0);
        assertThat(rec.get("id").asLong()).isEqualTo(unsubId);
        assertThat(rec.get("channel").asText()).isEqualTo("EMAIL");
        assertThat(rec.get("receiverAddr").asText()).isEqualTo(EMAIL);
        assertThat(rec.get("reason").asText()).isEqualTo("不想收邮件");

        ResponseEntity<String> del = rest.exchange("/api/v1/notification/unsubscribes/" + unsubId,
                HttpMethod.DELETE, new HttpEntity<>(authHeaders()), String.class);
        expectOk("/api/v1/notification/unsubscribes/{id}", del);
        Integer remain = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_notification_unsubscribe WHERE id=?", Integer.class, unsubId);
        assertThat(remain).isZero();

        ResponseEntity<String> delAgain = rest.exchange("/api/v1/notification/unsubscribes/" + unsubId,
                HttpMethod.DELETE, new HttpEntity<>(authHeaders()), String.class);
        assertThat(delAgain.getStatusCode().value()).isEqualTo(404);
        assertThat(om.readTree(delAgain.getBody()).get("code").asInt()).isEqualTo(13005);

        // 无 token → 401
        HttpHeaders noAuth = new HttpHeaders();
        noAuth.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> r1 = rest.exchange("/api/v1/notification/messages", HttpMethod.GET,
                new HttpEntity<>(noAuth), String.class);
        assertThat(r1.getStatusCode().value()).isEqualTo(401);
        ResponseEntity<String> r2 = rest.exchange("/api/v1/notification/unsubscribes", HttpMethod.GET,
                new HttpEntity<>(noAuth), String.class);
        assertThat(r2.getStatusCode().value()).isEqualTo(401);
        ResponseEntity<String> r3 = rest.exchange("/api/v1/notification/messages/1/retry", HttpMethod.POST,
                new HttpEntity<>("", noAuth), String.class);
        assertThat(r3.getStatusCode().value()).isEqualTo(401);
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

    private JsonNode expectOk(String path, ResponseEntity<String> resp) throws Exception {
        assertThat(resp.getStatusCode().value())
                .as("%s 应 200，实际响应: %s", path, resp.getBody())
                .isEqualTo(200);
        JsonNode root = om.readTree(resp.getBody());
        assertThat(root.get("code").asInt()).as("%s 响应 code", path).isZero();
        return root.get("data");
    }

    private long seedMessage(String tag, String channel, String receiverAddr, String status,
                             int retryCount, String lastError, String subject, String content) {
        String no = MSG_PREFIX + tag;
        jdbc.update("INSERT INTO t_notification_message (tenant_id, message_no, template_code, channel, locale, "
                        + "receiver_addr, subject, content, status, retry_count, max_retry, last_error, "
                        + "created_at, updated_at, deleted, version) "
                        + "VALUES (?, ?, 'ORDER_STATUS', ?, 'zh-CN', ?, ?, ?, ?, ?, 3, ?, NOW(), NOW(), 0, 1)",
                TENANT, no, channel, receiverAddr, subject, content, status, retryCount, lastError);
        Long id = jdbc.queryForObject(
                "SELECT id FROM t_notification_message WHERE tenant_id=? AND message_no=?", Long.class, TENANT, no);
        assertThat(id).isNotNull();
        return id;
    }

    private void cleanup() {
        jdbc.update("DELETE FROM t_notification_message WHERE tenant_id=? AND message_no LIKE CONCAT(?, '%')",
                TENANT, MSG_PREFIX);
        jdbc.update("DELETE FROM notification_send_log WHERE tenant_id=? AND receiver IN (?, ?)", TENANT, EMAIL, PHONE);
        jdbc.update("DELETE FROM t_notification_unsubscribe WHERE tenant_id=? AND receiver_addr IN (?, ?)",
                TENANT, EMAIL, PHONE);
    }
}
