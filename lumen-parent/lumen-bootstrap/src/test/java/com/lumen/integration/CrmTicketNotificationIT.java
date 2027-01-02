package com.lumen.integration;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.common.tenant.TenantContext;
import com.lumen.cs.dto.CrmTicketDtos;
import com.lumen.cs.service.CrmTicketService;
import com.lumen.extension.outbox.EventOutbox;
import com.lumen.extension.outbox.EventOutboxMapper;
import com.lumen.extension.outbox.OutboxStatus;
import com.lumen.notification.config.NotificationProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 4.65 — crm.ticket.* 事件 → 通知消息全链路 IT：真实 outbox 派发 + 订阅器 + trigger 落库。
 *
 * <p>矩阵：created/started/resolved/closed → 客户绑定用户（IN_APP+EMAIL，无邮箱仅 IN_APP）；
 * assigned → 指派人 IN_APP；escalated → 客户 +SMS + 内部邮箱 EMAIL；rated → 不通知。
 */
@DisplayName("CRM Ticket Notification IT (4.65)")
@TestPropertySource(properties = "lumen.outbox.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CrmTicketNotificationIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final long OPERATOR = 1L;
    private static final long CUSTOMER_ID = 965001L;
    private static final long USER1_ID = 965002L;
    private static final long USER2_ID = 965003L;
    private static final long ASSIGNEE_ID = 965004L;
    private static final long LINK1_ID = 965005L;
    private static final long LINK2_ID = 965006L;

    private static final String RUN = UUID.randomUUID().toString().substring(0, 8);
    private static final String TITLE_PREFIX = "NTF-465-" + RUN;
    private static final String EMAIL1 = "ntf465-u1-" + RUN + "@example.com";
    private static final String PHONE1 = "139" + String.format("%08d", Math.abs(RUN.hashCode()) % 100_000_000);
    private static final String PHONE2 = "138" + String.format("%08d", Math.abs((RUN + "2").hashCode()) % 100_000_000);
    private static final String INTERNAL_EMAIL = "ntf465-ops-" + RUN + "@lumen.example.com";

    @Autowired private JdbcTemplate jdbc;
    @Autowired private EventOutboxMapper outboxMapper;
    @Autowired private CrmTicketService ticketService;
    @Autowired private NotificationProperties properties;
    @Autowired private BCryptPasswordEncoder passwordEncoder;

    private Long ticketId;

    @BeforeEach
    void setUp() {
        TenantContext.set(TENANT);
        seedFixture();
        properties.setInternalEmails(List.of(INTERNAL_EMAIL));
    }

    @AfterEach
    void tearDown() {
        cleanup();
        TenantContext.clear();
    }

    @Test
    @DisplayName("created/assigned/started/resolved/closed 全链路：消息行矩阵精确；rated 无通知")
    void lifecycleMatrix_andRatedSilent() {
        ticketId = createTicket();
        ticketService.assign(TENANT, ticketId, OPERATOR, new CrmTicketDtos.AssignRequest(ASSIGNEE_ID));
        ticketService.start(TENANT, ticketId, OPERATOR);
        ticketService.resolve(TENANT, ticketId, OPERATOR, new CrmTicketDtos.ResolveRequest("已处理"));
        ticketService.rate(TENANT, ticketId, OPERATOR, new CrmTicketDtos.RateRequest(5, "满意"));
        ticketService.close(TENANT, ticketId, OPERATOR);
        awaitOutboxDone(6);

        // created：U1 IN_APP+EMAIL，U2 仅 IN_APP（无邮箱）
        assertThat(msgCount("TICKET_CREATED", "IN_APP", "user:" + USER1_ID)).isEqualTo(1);
        assertThat(msgCount("TICKET_CREATED", "EMAIL", EMAIL1)).isEqualTo(1);
        assertThat(msgCount("TICKET_CREATED", "IN_APP", "user:" + USER2_ID)).isEqualTo(1);
        // assigned：仅指派人 IN_APP
        assertThat(msgCount("TICKET_ASSIGNED", "IN_APP", "user:" + ASSIGNEE_ID)).isEqualTo(1);
        // started/resolved/closed：3 事件 × 3 接收 = 9 行 TICKET_STATUS
        assertThat(msgCountByTemplate("TICKET_STATUS")).isEqualTo(9);
        // rated：无任何通知（TICKET_* 模板总量 = 3+1+9 = 13）
        assertThat(msgCountByTemplateLike("TICKET_%")).isEqualTo(13);
    }

    @Test
    @DisplayName("escalated：客户 IN_APP+EMAIL+SMS + 内部邮箱 EMAIL")
    void escalated_reachesSmsAndInternalEmails() {
        ticketId = createTicket();
        ticketService.escalate(TENANT, ticketId, OPERATOR, new CrmTicketDtos.EscalateRequest("客户催办升级"));
        awaitOutboxDone(1);

        assertThat(msgCount("TICKET_ESCALATED", "IN_APP", "user:" + USER1_ID)).isEqualTo(1);
        assertThat(msgCount("TICKET_ESCALATED", "EMAIL", EMAIL1)).isEqualTo(1);
        assertThat(msgCount("TICKET_ESCALATED", "SMS", PHONE1)).isEqualTo(1);
        assertThat(msgCount("TICKET_ESCALATED", "IN_APP", "user:" + USER2_ID)).isEqualTo(1);
        assertThat(msgCount("TICKET_ESCALATED", "SMS", PHONE2)).isEqualTo(1);
        assertThat(msgCount("TICKET_ESCALATED", "EMAIL", INTERNAL_EMAIL)).isEqualTo(1);
        // 客户工单标题进了模板渲染（subject 含 ticketNo 由 service 生成，这里验证 vars 已持久化）
        Integer withReason = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_notification_message WHERE tenant_id=? "
                        + "AND template_code='TICKET_ESCALATED' AND content LIKE ?",
                Integer.class, TENANT, "%客户催办升级%");
        assertThat(withReason).isEqualTo(6);
    }

    @Test
    @DisplayName("客户无绑定用户 → created 事件不产生任何通知消息")
    void noBoundUsers_skipsNotification() {
        ticketId = createTicketForCustomer(987654321L);
        awaitOutboxDone(1);
        assertThat(msgCount("TICKET_CREATED", "IN_APP", "user:" + USER1_ID)).isZero();
        assertThat(msgCountByTemplate("TICKET_CREATED")).isZero();
    }

    // --- helpers ---

    private long createTicket() {
        return createTicketForCustomer(CUSTOMER_ID);
    }

    private long createTicketForCustomer(long customerId) {
        CrmTicketDtos.View created = ticketService.create(TENANT, OPERATOR,
                new CrmTicketDtos.CreateRequest(TITLE_PREFIX + "-通知", "通知链路", "COMPLAINT",
                        "PORTAL", "HIGH", customerId, null, null));
        assertThat(created.id()).isNotNull();
        return created.id();
    }

    private Integer msgCount(String template, String channel, String addr) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_notification_message WHERE tenant_id=? "
                        + "AND template_code=? AND channel=? AND receiver_addr=?",
                Integer.class, TENANT, template, channel, addr);
    }

    private Integer msgCountByTemplate(String template) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_notification_message WHERE tenant_id=? AND template_code=?",
                Integer.class, TENANT, template);
    }

    private Integer msgCountByTemplateLike(String like) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_notification_message WHERE tenant_id=? AND template_code LIKE ?",
                Integer.class, TENANT, like);
    }

    private void awaitOutboxDone(int expected) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < deadline) {
            List<EventOutbox> rows = outboxMapper.selectList(new LambdaQueryWrapper<EventOutbox>()
                    .eq(EventOutbox::getAggregateType, "CRM_TICKET")
                    .eq(EventOutbox::getAggregateId, String.valueOf(ticketId)));
            if (rows.size() >= expected && rows.stream().allMatch(r ->
                    OutboxStatus.DONE.name().equals(r.getStatus())
                            || OutboxStatus.DEAD_LETTER.name().equals(r.getStatus()))) {
                assertThat(rows).as("工单事件不能进死信")
                        .allMatch(r -> OutboxStatus.DONE.name().equals(r.getStatus()));
                return;
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
        throw new IllegalStateException("outbox 超时未全部 DONE: ticketId=" + ticketId);
    }

    private void seedFixture() {
        jdbc.update("INSERT INTO wms_customer (id, tenant_id, code, name, deleted, version, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, 0, 1, NOW(), NOW())",
                CUSTOMER_ID, TENANT, "NTF-465-C-" + RUN, "工单通知 IT 客户");
        String hash = passwordEncoder.encode("ntf465-pass");
        jdbc.update("INSERT INTO sys_user (id, tenant_id, username, password_hash, real_name, email, phone, "
                        + "status, version, deleted, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, 1, 0, 0, NOW(), NOW())",
                USER1_ID, TENANT, "ntf465_u1_" + RUN, hash, "工单通知 U1", EMAIL1, PHONE1);
        jdbc.update("INSERT INTO sys_user (id, tenant_id, username, password_hash, real_name, phone, "
                        + "status, version, deleted, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, 1, 0, 0, NOW(), NOW())",
                USER2_ID, TENANT, "ntf465_u2_" + RUN, hash, "工单通知 U2", PHONE2);
        jdbc.update("INSERT INTO sys_user (id, tenant_id, username, password_hash, real_name, "
                        + "status, version, deleted, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, 1, 0, 0, NOW(), NOW())",
                ASSIGNEE_ID, TENANT, "ntf465_asg_" + RUN, hash, "工单通知指派人");
        jdbc.update("INSERT INTO t_customer_user_link (id, tenant_id, user_id, customer_id, is_primary, "
                        + "deleted, version, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, 1, 0, 1, NOW(), NOW())", LINK1_ID, TENANT, USER1_ID, CUSTOMER_ID);
        jdbc.update("INSERT INTO t_customer_user_link (id, tenant_id, user_id, customer_id, is_primary, "
                        + "deleted, version, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, 0, 0, 1, NOW(), NOW())", LINK2_ID, TENANT, USER2_ID, CUSTOMER_ID);
    }

    private void cleanup() {
        jdbc.update("DELETE FROM t_notification_message WHERE tenant_id=? AND (receiver_addr IN (?, ?, ?, ?) "
                        + "OR receiver_addr LIKE ?)",
                TENANT, EMAIL1, PHONE1, PHONE2, INTERNAL_EMAIL, "user:965%");
        jdbc.update("DELETE FROM notification_send_log WHERE tenant_id=? AND receiver IN (?, ?, ?)",
                TENANT, EMAIL1, PHONE1, PHONE2);
        jdbc.update("DELETE FROM t_event_outbox WHERE aggregate_type='CRM_TICKET' AND tenant_id=? "
                        + "AND aggregate_id IN (SELECT CAST(id AS CHAR) FROM t_crm_ticket "
                        + "WHERE tenant_id=? AND title LIKE ?)", TENANT, TENANT, TITLE_PREFIX + "%");
        jdbc.update("DELETE FROM t_crm_ticket_log WHERE tenant_id=? AND ticket_id IN "
                        + "(SELECT id FROM t_crm_ticket WHERE tenant_id=? AND title LIKE ?)",
                TENANT, TENANT, TITLE_PREFIX + "%");
        jdbc.update("DELETE FROM t_crm_ticket WHERE tenant_id=? AND title LIKE ?", TENANT, TITLE_PREFIX + "%");
        jdbc.update("DELETE FROM t_customer_user_link WHERE id IN (?, ?)", LINK1_ID, LINK2_ID);
        jdbc.update("DELETE FROM sys_user WHERE id IN (?, ?, ?)", USER1_ID, USER2_ID, ASSIGNEE_ID);
        jdbc.update("DELETE FROM wms_customer WHERE id=?", CUSTOMER_ID);
    }
}
