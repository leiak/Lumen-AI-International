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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 4.61 — CRM 服务工单管理端 API IT：
 * 新建 → 分派 → 开始 → 升级 → 解决 → 满意度回访 → 备注 → 关闭 全链路；
 * 详情流水顺序；列表/筛选；assignees；状态守卫（409 409004/409005/409006）、参数校验（400/400005）、无 token 401。
 */
@DisplayName("CRM Ticket API IT (4.61)")
class CrmTicketApiIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final String RUN = UUID.randomUUID().toString().substring(0, 8);
    private static final String TITLE_PREFIX = "IT-461-" + RUN;

    @Autowired private ObjectMapper om;
    @Autowired private JdbcTemplate jdbc;

    private String token;

    @BeforeEach
    void setUp() throws Exception {
        login();
        cleanup();
    }

    @AfterEach
    void tearDown() {
        cleanup();
    }

    @Test
    @DisplayName("全链路：新建 → 分派 → 开始 → 升级 → 解决 → 满意度 → 备注 → 关闭 + 流水/列表/assignees")
    void fullFlowClearsClosedLoop() throws Exception {
        JsonNode created = postOk("/api/v1/cs/tickets",
                "{\"title\":\"" + TITLE_PREFIX + "-理赔投诉\",\"description\":\"箱内货物破损\","
                        + "\"ticketType\":\"COMPLAINT\",\"source\":\"PHONE\",\"priority\":\"HIGH\","
                        + "\"customerId\":42,\"orderId\":11,\"exceptionId\":5}");
        long id = created.get("id").asLong();
        String ticketNo = created.get("ticketNo").asText();
        assertThat(ticketNo).startsWith("TK");
        assertThat(created.get("status").asText()).isEqualTo("NEW");
        assertThat(created.get("escalated").asBoolean()).isFalse();
        assertThat(created.get("escalationLevel").asInt()).isZero();
        assertThat(created.get("ticketType").asText()).isEqualTo("COMPLAINT");
        assertThat(created.get("priority").asText()).isEqualTo("HIGH");
        assertThat(created.get("customerId").asLong()).isEqualTo(42L);
        assertThat(created.get("orderId").asLong()).isEqualTo(11L);
        assertThat(created.get("exceptionId").asLong()).isEqualTo(5L);
        assertThat(created.get("createdBy").asLong()).isEqualTo(1L);
        assertThat(created.get("createdByName").asText()).isEqualTo("超级管理员");
        assertThat(created.get("logs").size()).isEqualTo(1);
        assertThat(created.get("logs").get(0).get("action").asText()).isEqualTo("CREATE");

        JsonNode assigned = postOk("/api/v1/cs/tickets/" + id + "/assign", "{\"assigneeId\":1}");
        assertThat(assigned.get("status").asText()).isEqualTo("ASSIGNED");
        assertThat(assigned.get("assigneeId").asLong()).isEqualTo(1L);
        assertThat(assigned.get("assigneeName").asText()).isEqualTo("超级管理员");
        assertThat(assigned.get("assignedAt").isNull()).isFalse();

        JsonNode started = postOk("/api/v1/cs/tickets/" + id + "/start", "");
        assertThat(started.get("status").asText()).isEqualTo("IN_PROGRESS");
        assertThat(started.get("startedAt").isNull()).isFalse();

        JsonNode escalated = postOk("/api/v1/cs/tickets/" + id + "/escalate",
                "{\"reason\":\"客户多次催办\"}");
        assertThat(escalated.get("status").asText()).isEqualTo("IN_PROGRESS");
        assertThat(escalated.get("escalated").asBoolean()).isTrue();
        assertThat(escalated.get("escalationLevel").asInt()).isEqualTo(1);

        JsonNode resolved = postOk("/api/v1/cs/tickets/" + id + "/resolve",
                "{\"resolution\":\"已退款并致歉\"}");
        assertThat(resolved.get("status").asText()).isEqualTo("RESOLVED");
        assertThat(resolved.get("resolution").asText()).isEqualTo("已退款并致歉");
        assertThat(resolved.get("resolvedAt").isNull()).isFalse();

        JsonNode rated = postOk("/api/v1/cs/tickets/" + id + "/rate",
                "{\"rating\":5,\"comment\":\"处理很及时\"}");
        assertThat(rated.get("satisfactionRating").asInt()).isEqualTo(5);
        assertThat(rated.get("satisfactionComment").asText()).isEqualTo("处理很及时");
        assertThat(rated.get("ratedAt").isNull()).isFalse();

        JsonNode commented = postOk("/api/v1/cs/tickets/" + id + "/comment",
                "{\"content\":\"电话回访完成\"}");
        assertThat(commented.get("logs").size()).isEqualTo(1);
        assertThat(commented.get("logs").get(0).get("action").asText()).isEqualTo("COMMENT");

        JsonNode closed = postOk("/api/v1/cs/tickets/" + id + "/close", "");
        assertThat(closed.get("status").asText()).isEqualTo("CLOSED");
        assertThat(closed.get("closedAt").isNull()).isFalse();

        // 详情：8 条流水按时间正序，操作人快照落库
        JsonNode detail = getOk("/api/v1/cs/tickets/" + id);
        assertThat(detail.get("ticketNo").asText()).isEqualTo(ticketNo);
        JsonNode logs = detail.get("logs");
        List<String> actions = new ArrayList<>();
        logs.forEach(l -> actions.add(l.get("action").asText()));
        assertThat(actions).containsExactly(
                "CREATE", "ASSIGN", "START", "ESCALATE", "RESOLVE", "RATE", "COMMENT", "CLOSE");
        assertThat(logs.get(0).get("operatorName").asText()).isEqualTo("超级管理员");
        assertThat(logs.get(3).get("content").asText()).isEqualTo("客户多次催办");
        assertThat(logs.get(4).get("content").asText()).isEqualTo("已退款并致歉");

        // 列表：keyword + 状态/优先级/类型筛选
        JsonNode page = getOk("/api/v1/cs/tickets?keyword=" + RUN
                + "&status=CLOSED&priority=HIGH&ticketType=COMPLAINT&current=1&size=20");
        assertThat(page.get("total").asLong()).isEqualTo(1);
        JsonNode row = page.get("records").get(0);
        assertThat(row.get("id").asLong()).isEqualTo(id);
        assertThat(row.get("ticketNo").asText()).isEqualTo(ticketNo);
        assertThat(row.get("status").asText()).isEqualTo("CLOSED");
        assertThat(row.get("escalated").asBoolean()).isTrue();
        assertThat(row.get("logs").size()).isZero();

        // 可分派用户
        JsonNode assignees = getOk("/api/v1/cs/tickets/assignees");
        assertThat(assignees.isArray()).isTrue();
        boolean hasAdmin = false;
        for (JsonNode u : assignees) {
            if (u.get("id").asLong() == 1L && "admin".equals(u.get("username").asText())) {
                hasAdmin = true;
            }
        }
        assertThat(hasAdmin).as("assignees 应包含 admin(1)").isTrue();
    }

    @Test
    @DisplayName("状态守卫：越级 409/409004、重复评价 409/409005、升级上限 409/409006、非法参数 400/400005")
    void stateAndParamGuards() throws Exception {
        // 新建工单：越级动作全部 409 409004
        JsonNode created = postOk("/api/v1/cs/tickets",
                "{\"title\":\"" + TITLE_PREFIX + "-守卫\",\"ticketType\":\"INQUIRY\"}");
        long id = created.get("id").asLong();

        expectError(HttpMethod.POST, "/api/v1/cs/tickets/" + id + "/start", "", 409, 409004);
        expectError(HttpMethod.POST, "/api/v1/cs/tickets/" + id + "/close", "", 409, 409004);
        expectError(HttpMethod.POST, "/api/v1/cs/tickets/" + id + "/rate", "{\"rating\":5}", 409, 409004);

        // 参数校验：缺必填 → 400；非法枚举 / 无效处理人 → 400 400005
        expectStatus(HttpMethod.POST, "/api/v1/cs/tickets/" + id + "/resolve", "{\"resolution\":\"\"}", 400);
        expectStatus(HttpMethod.POST, "/api/v1/cs/tickets/" + id + "/assign", "{}", 400);
        expectError(HttpMethod.POST, "/api/v1/cs/tickets/" + id + "/assign",
                "{\"assigneeId\":999999999}", 400, 400005);
        expectError(HttpMethod.POST, "/api/v1/cs/tickets",
                "{\"title\":\"" + TITLE_PREFIX + "-坏类型\",\"ticketType\":\"BAD\"}", 400, 400005);

        // 升级上限 3：第 4 次 409 409006
        for (int i = 1; i <= 3; i++) {
            JsonNode esc = postOk("/api/v1/cs/tickets/" + id + "/escalate",
                    "{\"reason\":\"升级" + i + "\"}");
            assertThat(esc.get("escalationLevel").asInt()).isEqualTo(i);
        }
        expectError(HttpMethod.POST, "/api/v1/cs/tickets/" + id + "/escalate",
                "{\"reason\":\"再升级\"}", 409, 409006);

        // 取消后不可再分派
        JsonNode cancelled = postOk("/api/v1/cs/tickets/" + id + "/cancel", "{\"reason\":\"重复提交\"}");
        assertThat(cancelled.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(cancelled.get("cancelReason").asText()).isEqualTo("重复提交");
        assertThat(cancelled.get("cancelledAt").isNull()).isFalse();
        expectError(HttpMethod.POST, "/api/v1/cs/tickets/" + id + "/assign",
                "{\"assigneeId\":1}", 409, 409004);

        // 正常解决 → 回访一次 → 再次回访 409 409005；RESOLVED 不可取消
        JsonNode flow = postOk("/api/v1/cs/tickets",
                "{\"title\":\"" + TITLE_PREFIX + "-评价\",\"ticketType\":\"CLAIM\"}");
        long fid = flow.get("id").asLong();
        postOk("/api/v1/cs/tickets/" + fid + "/assign", "{\"assigneeId\":1}");
        postOk("/api/v1/cs/tickets/" + fid + "/start", "");
        postOk("/api/v1/cs/tickets/" + fid + "/resolve", "{\"resolution\":\"已处理\"}");
        JsonNode rated = postOk("/api/v1/cs/tickets/" + fid + "/rate", "{\"rating\":4}");
        assertThat(rated.get("satisfactionRating").asInt()).isEqualTo(4);
        expectError(HttpMethod.POST, "/api/v1/cs/tickets/" + fid + "/rate",
                "{\"rating\":5}", 409, 409005);
        expectError(HttpMethod.POST, "/api/v1/cs/tickets/" + fid + "/cancel",
                "{\"reason\":\"撤销\"}", 409, 409004);
        // 越界评分也拒绝
        JsonNode flow2 = postOk("/api/v1/cs/tickets",
                "{\"title\":\"" + TITLE_PREFIX + "-越界\",\"ticketType\":\"OTHER\"}");
        long fid2 = flow2.get("id").asLong();
        postOk("/api/v1/cs/tickets/" + fid2 + "/assign", "{\"assigneeId\":1}");
        postOk("/api/v1/cs/tickets/" + fid2 + "/start", "");
        postOk("/api/v1/cs/tickets/" + fid2 + "/resolve", "{\"resolution\":\"已处理\"}");
        expectStatus(HttpMethod.POST, "/api/v1/cs/tickets/" + fid2 + "/rate", "{\"rating\":6}", 400);
    }

    @Test
    @DisplayName("无 token 访问工单端点 401")
    void unauthenticated401() {
        HttpHeaders noAuth = new HttpHeaders();
        noAuth.setContentType(MediaType.APPLICATION_JSON);
        for (Map.Entry<HttpMethod, String> e : List.of(
                Map.entry(HttpMethod.GET, "/api/v1/cs/tickets"),
                Map.entry(HttpMethod.GET, "/api/v1/cs/tickets/1"),
                Map.entry(HttpMethod.POST, "/api/v1/cs/tickets"))) {
            ResponseEntity<String> r = rest.exchange(e.getValue(), e.getKey(),
                    new HttpEntity<>("{}", noAuth), String.class);
            assertThat(r.getStatusCode().value()).as(e.getValue()).isEqualTo(401);
        }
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

    private void expectStatus(HttpMethod method, String path, String body, int status) {
        ResponseEntity<String> resp = rest.exchange(path, method,
                new HttpEntity<>(body, authHeaders()), String.class);
        assertThat(resp.getStatusCode().value())
                .as("%s 应 %d，实际响应: %s", path, status, resp.getBody())
                .isEqualTo(status);
    }

    private void cleanup() {
        String like = TITLE_PREFIX + "%";
        jdbc.update("DELETE FROM t_event_outbox WHERE aggregate_type='CRM_TICKET' "
                + "AND aggregate_id IN (SELECT CAST(id AS CHAR) FROM t_crm_ticket "
                + "WHERE tenant_id=1 AND title LIKE ?)", like);
        jdbc.update("DELETE FROM t_crm_ticket_log WHERE ticket_id IN "
                + "(SELECT id FROM t_crm_ticket WHERE tenant_id=1 AND title LIKE ?)", like);
        jdbc.update("DELETE FROM t_crm_ticket WHERE tenant_id=1 AND title LIKE ?", like);
    }
}
