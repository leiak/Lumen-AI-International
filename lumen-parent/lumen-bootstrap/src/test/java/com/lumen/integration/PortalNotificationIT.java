package com.lumen.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lumen.common.api.R;
import com.lumen.common.tenant.TenantContext;
import com.lumen.notification.service.NotificationMessageService;
import com.lumen.notification.service.NotificationRecipient;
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
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 4.57 — 客户门户消息中心 IT（portal token）：只读本人 IN_APP 消息、未读数、已读幂等、全部已读、
 * 越权 404、退订 EMAIL/SMS 与后续触发跳过.
 */
@DisplayName("Portal Notification IT (4.57)")
class PortalNotificationIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final long CUSTOMER_ID = 958001L;
    private static final long USER_ID = 958002L;
    private static final long OTHER_USER_ID = 958003L;
    private static final long LINK_ID = 958004L;
    private static final long LINK_OTHER_ID = 958005L;
    private static final long USER_ROLE_ID = 958006L;

    private static final String RUN = UUID.randomUUID().toString().substring(0, 8);
    private static final String USERNAME = "ntf_portal_" + RUN;
    private static final String PASSWORD = "portal-pass-457";
    private static final String EMAIL = "ntf-portal-" + RUN + "@example.com";
    private static final String PHONE = "137" + String.format("%08d", Math.abs(RUN.hashCode()) % 100_000_000);
    private static final String MSG_PREFIX = "NTF-PT-" + RUN + "-";

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper om;
    @Autowired private BCryptPasswordEncoder passwordEncoder;
    @Autowired private NotificationMessageService messageService;

    private String token;
    private long baselineOutboxId;

    @BeforeEach
    void setUp() {
        cleanup();
        seedFixture();
        TenantContext.set(TENANT);
        Long max = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM t_event_outbox", Long.class);
        baselineOutboxId = max == null ? 0L : max;
        token = portalLogin();
    }

    @AfterEach
    void tearDown() {
        cleanup();
        jdbc.update("DELETE FROM t_event_outbox WHERE id > ?", baselineOutboxId);
        TenantContext.clear();
    }

    @Test
    @DisplayName("列表仅本人 IN_APP（unreadOnly/未读数）→ 单条已读幂等 → 全部已读；他人消息已读 404")
    void inboxFlowAndOwnershipGuard() throws Exception {
        long m1 = seedInApp("M1", USER_ID, null, "消息一", "正文一");
        long m2 = seedInApp("M2", USER_ID, null, "消息二", "正文二");
        long m3 = seedInApp("M3", USER_ID, "NOW()", "消息三", "正文三");
        long other = seedInApp("OTHER", OTHER_USER_ID, null, "他人消息", "他人正文");

        JsonNode page = getOk("/api/customer/notifications?pageNum=1&pageSize=10");
        assertThat(page.get("total").asLong()).isEqualTo(3);
        assertThat(page.get("records")).hasSize(3);
        assertThat(page.get("records").findValuesAsText("id"))
                .containsExactly(String.valueOf(m3), String.valueOf(m2), String.valueOf(m1));
        assertThat(page.get("records").findValuesAsText("channel")).allMatch("IN_APP"::equals);

        JsonNode unreadPage = getOk("/api/customer/notifications?pageNum=1&pageSize=10&unreadOnly=true");
        assertThat(unreadPage.get("total").asLong()).isEqualTo(2);
        assertThat(unreadPage.get("records").findValuesAsText("id"))
                .containsExactly(String.valueOf(m2), String.valueOf(m1));

        JsonNode count = getOk("/api/customer/notifications/unread-count");
        assertThat(count.get("count").asLong()).isEqualTo(2);

        // 单条已读
        JsonNode read1 = expectOk("/api/customer/notifications/{id}/read", rest.exchange(
                "/api/customer/notifications/" + m1 + "/read", HttpMethod.POST,
                new HttpEntity<>("", portalHeaders()), String.class));
        assertThat(read1.get("id").asLong()).isEqualTo(m1);
        assertThat(read1.get("readAt").isNull()).isFalse();
        Object firstReadAt = jdbc.queryForObject(
                "SELECT read_at FROM t_notification_message WHERE id=?", Object.class, m1);
        assertThat(firstReadAt).isNotNull();

        // 幂等：再次已读 200，数据库 read_at 不被改写
        JsonNode readAgain = expectOk("/api/customer/notifications/{id}/read", rest.exchange(
                "/api/customer/notifications/" + m1 + "/read", HttpMethod.POST,
                new HttpEntity<>("", portalHeaders()), String.class));
        assertThat(readAgain.get("readAt").isNull()).isFalse();
        Object secondReadAt = jdbc.queryForObject(
                "SELECT read_at FROM t_notification_message WHERE id=?", Object.class, m1);
        assertThat(secondReadAt).isEqualTo(firstReadAt);
        assertThat(getOk("/api/customer/notifications/unread-count").get("count").asLong()).isEqualTo(1);

        // 全部已读：仅剩 m2 未读 → updated=1
        JsonNode readAll = expectOk("/api/customer/notifications/read-all", rest.exchange(
                "/api/customer/notifications/read-all", HttpMethod.POST,
                new HttpEntity<>("", portalHeaders()), String.class));
        assertThat(readAll.get("updated").asInt()).isEqualTo(1);
        assertThat(getOk("/api/customer/notifications/unread-count").get("count").asLong()).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_notification_message WHERE tenant_id=? AND receiver_user_id=? "
                        + "AND read_at IS NULL", Integer.class, TENANT, USER_ID)).isZero();

        // 他人消息已读 → 404 / 13007，且未改动
        ResponseEntity<String> forbidden = rest.exchange(
                "/api/customer/notifications/" + other + "/read", HttpMethod.POST,
                new HttpEntity<>("", portalHeaders()), String.class);
        assertThat(forbidden.getStatusCode().value()).isEqualTo(404);
        assertThat(om.readTree(forbidden.getBody()).get("code").asInt()).isEqualTo(13007);
        Map<String, Object> otherRow = jdbc.queryForMap(
                "SELECT read_at AS read_at FROM t_notification_message WHERE id=?", other);
        assertThat(otherRow.get("read_at")).isNull();
    }

    @Test
    @DisplayName("门户退订 EMAIL/SMS（幂等/非法渠道 400）→ 后续 trigger 跳过已退订渠道的 EMAIL 与 SMS")
    void unsubscribeAndTriggerSkips() throws Exception {
        // 先无退订触发一次：站内信 + 邮件都创建
        Map<String, Object> vars = new LinkedHashMap<>();
        vars.put("orderNo", "NTF-PT-ORD");
        vars.put("fromState", "DRAFT");
        vars.put("toState", "CONFIRMED");
        vars.put("action", "confirm");
        int createdBefore = messageService.trigger(TENANT, "ORDER_STATUS", "portal.it", "ORDER", 1L,
                List.of(new NotificationRecipient("IN_APP", USER_ID, CUSTOMER_ID, "user:" + USER_ID),
                        new NotificationRecipient("EMAIL", USER_ID, CUSTOMER_ID, EMAIL)),
                vars, null);
        assertThat(createdBefore).isEqualTo(2);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_notification_message WHERE tenant_id=? AND template_code='ORDER_STATUS' "
                        + "AND channel='EMAIL' AND receiver_addr=?", Integer.class, TENANT, EMAIL)).isEqualTo(1);

        // 退订 EMAIL
        JsonNode unsub = expectOk("/api/customer/notifications/unsubscribe", rest.exchange(
                "/api/customer/notifications/unsubscribe", HttpMethod.POST,
                new HttpEntity<>("{\"channel\":\"EMAIL\",\"reason\":\"不想收邮件\"}", portalHeaders()),
                String.class));
        assertThat(unsub.get("channel").asText()).isEqualTo("EMAIL");
        assertThat(unsub.get("receiverAddr").asText()).isEqualTo(EMAIL);
        assertThat(unsub.get("reason").asText()).isEqualTo("不想收邮件");
        long unsubId = unsub.get("id").asLong();

        // 幂等重复退订 → 同一行
        JsonNode unsubAgain = expectOk("/api/customer/notifications/unsubscribe", rest.exchange(
                "/api/customer/notifications/unsubscribe", HttpMethod.POST,
                new HttpEntity<>("{\"channel\":\"EMAIL\",\"reason\":\"再次点击\"}", portalHeaders()),
                String.class));
        assertThat(unsubAgain.get("id").asLong()).isEqualTo(unsubId);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_notification_unsubscribe WHERE tenant_id=? AND channel='EMAIL' "
                        + "AND receiver_addr=?", Integer.class, TENANT, EMAIL)).isEqualTo(1);

        // 退订 SMS
        JsonNode sms = expectOk("/api/customer/notifications/unsubscribe", rest.exchange(
                "/api/customer/notifications/unsubscribe", HttpMethod.POST,
                new HttpEntity<>("{\"channel\":\"SMS\"}", portalHeaders()), String.class));
        assertThat(sms.get("channel").asText()).isEqualTo("SMS");
        assertThat(sms.get("receiverAddr").asText()).isEqualTo(PHONE);

        // 非法渠道 IM → 400 / 13006
        ResponseEntity<String> badChannel = rest.exchange(
                "/api/customer/notifications/unsubscribe", HttpMethod.POST,
                new HttpEntity<>("{\"channel\":\"IM\"}", portalHeaders()), String.class);
        assertThat(badChannel.getStatusCode().value()).isEqualTo(400);
        assertThat(om.readTree(badChannel.getBody()).get("code").asInt()).isEqualTo(13006);

        // 缺 channel → 400 参数校验
        ResponseEntity<String> blankChannel = rest.exchange(
                "/api/customer/notifications/unsubscribe", HttpMethod.POST,
                new HttpEntity<>("{}", portalHeaders()), String.class);
        assertThat(blankChannel.getStatusCode().value()).isEqualTo(400);

        // 退订后再次触发 ORDER_STATUS（站内信 + 邮件）：仅站内信创建
        int createdAfter = messageService.trigger(TENANT, "ORDER_STATUS", "portal.it", "ORDER", 1L,
                List.of(new NotificationRecipient("IN_APP", USER_ID, CUSTOMER_ID, "user:" + USER_ID),
                        new NotificationRecipient("EMAIL", USER_ID, CUSTOMER_ID, EMAIL)),
                vars, null);
        assertThat(createdAfter).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_notification_message WHERE tenant_id=? AND template_code='ORDER_STATUS' "
                        + "AND channel='EMAIL' AND receiver_addr=?", Integer.class, TENANT, EMAIL)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_notification_message WHERE tenant_id=? AND template_code='ORDER_STATUS' "
                        + "AND channel='IN_APP' AND receiver_user_id=?", Integer.class, TENANT, USER_ID)).isEqualTo(2);

        // 退订短信后触发异常升级（EMAIL+SMS 两个地址均已退订）→ 0 条
        Map<String, Object> exVars = new LinkedHashMap<>();
        exVars.put("orderNo", "NTF-PT-ORD");
        exVars.put("reason", "SLA 超时");
        int escalated = messageService.trigger(TENANT, "EXCEPTION_ESCALATED", "portal.it", "ORDER", 1L,
                List.of(new NotificationRecipient("EMAIL", USER_ID, CUSTOMER_ID, EMAIL),
                        new NotificationRecipient("SMS", USER_ID, CUSTOMER_ID, PHONE)),
                exVars, null);
        assertThat(escalated).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_notification_message WHERE tenant_id=? AND template_code='EXCEPTION_ESCALATED' "
                        + "AND receiver_addr IN (?, ?)", Integer.class, TENANT, EMAIL, PHONE)).isZero();
    }

    // ---------------------------------------------------------------- helpers

    private void seedFixture() {
        jdbc.update("INSERT INTO wms_customer (id, tenant_id, code, name, deleted, version, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, 0, 1, NOW(), NOW())",
                CUSTOMER_ID, TENANT, "NTF-PT-C-" + RUN, "门户通知 IT 客户");
        String hash = passwordEncoder.encode(PASSWORD);
        jdbc.update("INSERT INTO sys_user (id, tenant_id, username, password_hash, real_name, email, phone, "
                        + "status, version, deleted, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, 1, 0, 0, NOW(), NOW())",
                USER_ID, TENANT, USERNAME, hash, "门户通知 IT 用户", EMAIL, PHONE);
        jdbc.update("INSERT INTO sys_user (id, tenant_id, username, password_hash, real_name, "
                        + "status, version, deleted, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, 1, 0, 0, NOW(), NOW())",
                OTHER_USER_ID, TENANT, USERNAME + "_other", hash, "他人");
        jdbc.update("INSERT INTO sys_user_role (id, user_id, role_id, tenant_id, created_at) "
                + "VALUES (?, ?, 14, ?, NOW())", USER_ROLE_ID, USER_ID, TENANT);
        jdbc.update("INSERT INTO t_customer_user_link (id, tenant_id, user_id, customer_id, is_primary, "
                        + "deleted, version, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, 1, 0, 1, NOW(), NOW())",
                LINK_ID, TENANT, USER_ID, CUSTOMER_ID);
        jdbc.update("INSERT INTO t_customer_user_link (id, tenant_id, user_id, customer_id, is_primary, "
                        + "deleted, version, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, 0, 0, 1, NOW(), NOW())",
                LINK_OTHER_ID, TENANT, OTHER_USER_ID, CUSTOMER_ID);
    }

    private String portalLogin() {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.set("X-Tenant-Id", "1");
        String body = "{\"username\":\"" + USERNAME + "\",\"password\":\"" + PASSWORD + "\"}";
        @SuppressWarnings("unchecked")
        ResponseEntity<R> resp = rest.exchange("/api/auth/portal/login", HttpMethod.POST,
                new HttpEntity<>(body, h), R.class);
        assertThat(resp.getStatusCode().value()).isEqualTo(200);
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) resp.getBody().getData();
        String t = (String) data.get("token");
        assertThat(t).isNotBlank();
        return t;
    }

    private HttpHeaders portalHeaders() {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.set("X-Tenant-Id", "1");
        h.setBearerAuth(token);
        return h;
    }

    private JsonNode getOk(String path) throws Exception {
        ResponseEntity<String> resp = rest.exchange(path, HttpMethod.GET,
                new HttpEntity<>(portalHeaders()), String.class);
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

    /** seed 站内信一行（readAtExpr: null 表示未读，否则 SQL NOW()）。 */
    private long seedInApp(String tag, long receiverUserId, String readAtExpr,
                           String subject, String content) {
        String no = MSG_PREFIX + tag;
        String readAt = readAtExpr == null ? "NULL" : readAtExpr;
        jdbc.update("INSERT INTO t_notification_message (tenant_id, message_no, template_code, channel, locale, "
                        + "receiver_user_id, receiver_customer_id, receiver_addr, subject, content, status, "
                        + "retry_count, max_retry, sent_at, read_at, created_at, updated_at, deleted, version) "
                        + "VALUES (?, ?, 'ORDER_STATUS', 'IN_APP', 'zh-CN', ?, ?, ?, ?, ?, 'SENT', 0, 3, NOW(), "
                        + readAt + ", NOW(), NOW(), 0, 1)",
                TENANT, no, receiverUserId, CUSTOMER_ID, "user:" + receiverUserId, subject, content);
        Long id = jdbc.queryForObject(
                "SELECT id FROM t_notification_message WHERE tenant_id=? AND message_no=?", Long.class, TENANT, no);
        assertThat(id).isNotNull();
        return id;
    }

    private void cleanup() {
        jdbc.update("DELETE FROM t_notification_message WHERE tenant_id=? AND receiver_addr IN (?, ?, ?, ?)",
                TENANT, EMAIL, PHONE, "user:" + USER_ID, "user:" + OTHER_USER_ID);
        jdbc.update("DELETE FROM notification_send_log WHERE tenant_id=? AND receiver IN (?, ?)", TENANT, EMAIL, PHONE);
        jdbc.update("DELETE FROM t_notification_unsubscribe WHERE tenant_id=? AND receiver_addr IN (?, ?)",
                TENANT, EMAIL, PHONE);
        jdbc.update("DELETE FROM t_customer_user_link WHERE id IN (?, ?)", LINK_ID, LINK_OTHER_ID);
        jdbc.update("DELETE FROM sys_user_role WHERE id=?", USER_ROLE_ID);
        jdbc.update("DELETE FROM sys_user WHERE id IN (?, ?)", USER_ID, OTHER_USER_ID);
        jdbc.update("DELETE FROM wms_customer WHERE id=?", CUSTOMER_ID);
    }
}
