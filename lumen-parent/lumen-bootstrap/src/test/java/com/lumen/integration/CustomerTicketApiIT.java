package com.lumen.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lumen.common.api.R;
import com.lumen.common.tenant.TenantContext;
import com.lumen.cs.dto.CrmTicketDtos;
import com.lumen.cs.service.CrmTicketService;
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

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 4.64 — 客户门户工单自助 IT（portal token）：
 * 建单（source=PORTAL/customerId 强制）→ 我的工单列表 → 详情流水 → 管理端推进至 RESOLVED
 * → 门户满意度评价（重复 409）→ 补充说明；参数守卫（400）、跨客户 403/403001、无 token 401。
 */
@DisplayName("Customer Ticket API IT (4.64)")
class CustomerTicketApiIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final long CUSTOMER_ID = 964001L;
    private static final long USER_ID = 964002L;
    private static final long LINK_ID = 964003L;
    private static final long USER_ROLE_ID = 964004L;

    private static final long RUN = System.currentTimeMillis();
    private static final String USERNAME = "tkt_portal_" + UUID.randomUUID().toString().substring(0, 8);
    private static final String PASSWORD = "portal-pass-464";
    private static final String EMAIL = "tkt-portal-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
    private static final String TITLE_PREFIX = "IT-464-" + RUN + "-";

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper om;
    @Autowired private BCryptPasswordEncoder passwordEncoder;
    @Autowired private CrmTicketService crmTicketService;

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
    @DisplayName("门户建单(PORTAL/customerId 强制) → 列表仅本客户 → 详情流水 → 管理端推进 → 评价一次 → 重复评价 409 → 补充说明")
    void portalFlowAndSingleRating() throws Exception {
        // 1. 门户建单：body 混入伪造 customerId/orderId 也必须被忽略
        JsonNode created = postOk("/api/customer/tickets",
                "{\"title\":\"" + TITLE_PREFIX + "货物破损\",\"description\":\"箱内货物破损\","
                        + "\"ticketType\":\"COMPLAINT\",\"priority\":\"HIGH\","
                        + "\"customerId\":999999,\"orderId\":888888}");
        long id = created.get("id").asLong();
        assertThat(created.get("ticketNo").asText()).startsWith("TK");
        assertThat(created.get("source").asText()).isEqualTo("PORTAL");
        assertThat(created.get("customerId").asLong()).isEqualTo(CUSTOMER_ID);
        assertThat(created.get("orderId").isNull()).isTrue();
        assertThat(created.get("exceptionId").isNull()).isTrue();
        assertThat(created.get("status").asText()).isEqualTo("NEW");
        assertThat(created.get("createdBy").asLong()).isEqualTo(USER_ID);
        assertThat(created.get("logs").size()).isEqualTo(1);

        // 2. 建单事件进 outbox（crm.ticket.created）
        Integer createdEvents = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_event_outbox WHERE id > ? AND event_type='crm.ticket.created' "
                        + "AND aggregate_type='CRM_TICKET'", Integer.class, baselineOutboxId);
        assertThat(createdEvents).isGreaterThanOrEqualTo(1);

        // 3. 我的工单列表：仅本客户（种子另一客户的工单不可见）
        Long otherId = crmTicketService.create(TENANT, 1L, new CrmTicketDtos.CreateRequest(
                TITLE_PREFIX + "他人工单", null, "INQUIRY", "PHONE", "NORMAL",
                999999L, null, null)).id();
        JsonNode page = getOk("/api/customer/tickets?current=1&size=50&keyword=" + RUN);
        assertThat(page.get("total").asLong()).isEqualTo(1);
        assertThat(page.get("records").get(0).get("id").asLong()).isEqualTo(id);

        // 4. 管理端推进 NEW → ASSIGNED → IN_PROGRESS → RESOLVED
        crmTicketService.assign(TENANT, id, 1L, new CrmTicketDtos.AssignRequest(1L));
        crmTicketService.start(TENANT, id, 1L);
        crmTicketService.resolve(TENANT, id, 1L, new CrmTicketDtos.ResolveRequest("已安排补发"));

        // 5. 门户详情：状态/流水顺序
        JsonNode detail = getOk("/api/customer/tickets/" + id);
        assertThat(detail.get("status").asText()).isEqualTo("RESOLVED");
        assertThat(detail.get("resolution").asText()).isEqualTo("已安排补发");
        assertThat(detail.get("logs").size()).isEqualTo(4); // CREATE/ASSIGN/START/RESOLVE
        assertThat(detail.get("logs").get(0).get("action").asText()).isEqualTo("CREATE");
        assertThat(detail.get("logs").get(3).get("action").asText()).isEqualTo("RESOLVE");

        // 6. 门户满意度评价（一次）
        JsonNode rated = postOk("/api/customer/tickets/" + id + "/rate",
                "{\"rating\":5,\"comment\":\"处理很快\"}");
        assertThat(rated.get("satisfactionRating").asInt()).isEqualTo(5);
        assertThat(rated.get("satisfactionComment").asText()).isEqualTo("处理很快");
        assertThat(rated.get("ratedAt").isNull()).isFalse();

        // 7. 重复评价 → 409/409005
        expectError(HttpMethod.POST, "/api/customer/tickets/" + id + "/rate",
                "{\"rating\":4}", 409, 409005);

        // 8. 补充说明（动作方法只返回新增那条流水，对齐 4.61 管理端语义）
        JsonNode commented = postOk("/api/customer/tickets/" + id + "/comment",
                "{\"content\":\"补充：运单号 SF123\"}");
        assertThat(commented.get("logs").size()).isEqualTo(1);
        assertThat(commented.get("logs").get(0).get("action").asText()).isEqualTo("COMMENT");
        assertThat(commented.get("logs").get(0).get("operatorId").asLong()).isEqualTo(USER_ID);
        assertThat(commented.get("logs").get(0).get("content").asText()).isEqualTo("补充：运单号 SF123");

        // 9. 全量流水经详情返回：CREATE/ASSIGN/START/RESOLVE/RATE/COMMENT 共 6 条
        JsonNode after = getOk("/api/customer/tickets/" + id);
        assertThat(after.get("logs").size()).isEqualTo(6);
        assertThat(after.get("logs").get(5).get("action").asText()).isEqualTo("COMMENT");
    }

    @Test
    @DisplayName("守卫：空标题 400/400005、rating 越界 400、跨客户 403/403001（详情/评价/补充说明）")
    void guardsAndCrossCustomerForbidden() throws Exception {
        // 空标题 → 400（bean validation @NotBlank）
        ResponseEntity<String> blank = rest.exchange("/api/customer/tickets", HttpMethod.POST,
                new HttpEntity<>("{\"title\":\"\"}", portalHeaders()), String.class);
        assertThat(blank.getStatusCode().value()).isEqualTo(400);

        // rating 越界 → 400（@Min(1)）
        JsonNode created = postOk("/api/customer/tickets",
                "{\"title\":\"" + TITLE_PREFIX + "越界\",\"ticketType\":\"INQUIRY\"}");
        long id = created.get("id").asLong();
        ResponseEntity<String> badRating = rest.exchange(
                "/api/customer/tickets/" + id + "/rate", HttpMethod.POST,
                new HttpEntity<>("{\"rating\":0}", portalHeaders()), String.class);
        assertThat(badRating.getStatusCode().value()).isEqualTo(400);

        // 管理端建一条其它客户的工单 → 门户访问 403/403001
        Long otherId = crmTicketService.create(TENANT, 1L, new CrmTicketDtos.CreateRequest(
                TITLE_PREFIX + "他人", null, "CLAIM", "PHONE", "HIGH",
                964009L, null, null)).id();

        expectError(HttpMethod.GET, "/api/customer/tickets/" + otherId, null, 403, 403001);
        expectError(HttpMethod.POST, "/api/customer/tickets/" + otherId + "/rate",
                "{\"rating\":5}", 403, 403001);
        expectError(HttpMethod.POST, "/api/customer/tickets/" + otherId + "/comment",
                "{\"content\":\"越权\"}", 403, 403001);

        // 越权评价不得留下任何变更
        Integer rateLogs = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_crm_ticket_log WHERE ticket_id=? AND action IN ('RATE','COMMENT')",
                Integer.class, otherId);
        assertThat(rateLogs).isZero();
    }

    @Test
    @DisplayName("无 token 访问门户工单端点 → 401")
    void requiresPortalToken() {
        ResponseEntity<String> list = rest.exchange("/api/customer/tickets", HttpMethod.GET,
                new HttpEntity<>("", jsonHeaders()), String.class);
        assertThat(list.getStatusCode().value()).isEqualTo(401);

        ResponseEntity<String> create = rest.exchange("/api/customer/tickets", HttpMethod.POST,
                new HttpEntity<>("{\"title\":\"x\"}", jsonHeaders()), String.class);
        assertThat(create.getStatusCode().value()).isEqualTo(401);
    }

    // ---------------------------------------------------------------- helpers

    private void seedFixture() {
        jdbc.update("INSERT INTO wms_customer (id, tenant_id, code, name, deleted, version, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, 0, 1, NOW(), NOW())",
                CUSTOMER_ID, TENANT, "TKT-PT-C-" + RUN, "门户工单 IT 客户");
        String hash = passwordEncoder.encode(PASSWORD);
        jdbc.update("INSERT INTO sys_user (id, tenant_id, username, password_hash, real_name, email, phone, "
                        + "status, version, deleted, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, '13800000000', 1, 0, 0, NOW(), NOW())",
                USER_ID, TENANT, USERNAME, hash, "门户工单 IT 用户", EMAIL);
        jdbc.update("INSERT INTO sys_user_role (id, user_id, role_id, tenant_id, created_at) "
                + "VALUES (?, ?, 14, ?, NOW())", USER_ROLE_ID, USER_ID, TENANT);
        jdbc.update("INSERT INTO t_customer_user_link (id, tenant_id, user_id, customer_id, is_primary, "
                + "deleted, version, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, 1, 0, 1, NOW(), NOW())",
                LINK_ID, TENANT, USER_ID, CUSTOMER_ID);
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
        HttpHeaders h = jsonHeaders();
        h.set("X-Tenant-Id", "1");
        h.setBearerAuth(token);
        return h;
    }

    private HttpHeaders jsonHeaders() {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.set("X-Tenant-Id", "1");
        return h;
    }

    private JsonNode getOk(String path) throws Exception {
        ResponseEntity<String> resp = rest.exchange(path, HttpMethod.GET,
                new HttpEntity<>(portalHeaders()), String.class);
        return expectOk(path, resp);
    }

    private JsonNode postOk(String path, String body) throws Exception {
        ResponseEntity<String> resp = rest.exchange(path, HttpMethod.POST,
                new HttpEntity<>(body, portalHeaders()), String.class);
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

    private void expectError(HttpMethod method, String path, String body,
                             int expectedStatus, int expectedCode) throws Exception {
        ResponseEntity<String> resp = rest.exchange(path, method,
                new HttpEntity<>(body == null ? "" : body, portalHeaders()), String.class);
        assertThat(resp.getStatusCode().value())
                .as("%s 应 %d，实际响应: %s", path, expectedStatus, resp.getBody())
                .isEqualTo(expectedStatus);
        JsonNode root = om.readTree(resp.getBody());
        assertThat(root.get("code").asInt())
                .as("%s 应返回错误码 %d", path, expectedCode)
                .isEqualTo(expectedCode);
    }

    private void cleanup() {
        String like = TITLE_PREFIX + "%";
        jdbc.update("DELETE FROM t_event_outbox WHERE aggregate_type='CRM_TICKET' "
                + "AND aggregate_id IN (SELECT CAST(id AS CHAR) FROM t_crm_ticket "
                + "WHERE tenant_id=1 AND title LIKE ?)", like);
        jdbc.update("DELETE FROM t_crm_ticket_log WHERE ticket_id IN "
                + "(SELECT id FROM t_crm_ticket WHERE tenant_id=1 AND title LIKE ?)", like);
        jdbc.update("DELETE FROM t_crm_ticket WHERE tenant_id=1 AND title LIKE ?", like);
        jdbc.update("DELETE FROM t_customer_user_link WHERE id=?", LINK_ID);
        jdbc.update("DELETE FROM sys_user_role WHERE id=?", USER_ROLE_ID);
        jdbc.update("DELETE FROM sys_user WHERE id=?", USER_ID);
        jdbc.update("DELETE FROM wms_customer WHERE id=?", CUSTOMER_ID);
    }
}
