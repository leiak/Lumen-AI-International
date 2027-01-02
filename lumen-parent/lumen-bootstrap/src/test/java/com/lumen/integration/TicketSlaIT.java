package com.lumen.integration;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.common.tenant.TenantContext;
import com.lumen.cs.dto.CrmTicketDtos;
import com.lumen.cs.entity.CrmTicket;
import com.lumen.cs.listener.DeliveryExceptionTicketLinkListener;
import com.lumen.cs.mapper.CrmTicketMapper;
import com.lumen.cs.service.CrmTicketService;
import com.lumen.cs.service.TicketSlaService;
import com.lumen.dispatch.event.ExceptionEscalatedEvent;
import com.lumen.extension.outbox.EventOutbox;
import com.lumen.extension.outbox.EventOutboxMapper;
import com.lumen.extension.outbox.OutboxStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 4.66 — 工单 SLA 集成测试：V73 配置计时、超时自动升级（含 outbox 事件）、
 * 派送异常升级联动建单幂等。
 */
@DisplayName("Ticket SLA IT (4.66)")
@TestPropertySource(properties = "lumen.outbox.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class TicketSlaIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final long OPERATOR = 1L;
    private static final long EXCEPTION_ID = 966001L;
    private static final long ORDER_ID = 966002L;

    private static final String RUN = UUID.randomUUID().toString().substring(0, 8);
    private static final String TITLE_PREFIX = "SLA-466-" + RUN;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private CrmTicketService ticketService;
    @Autowired private CrmTicketMapper ticketMapper;
    @Autowired private TicketSlaService ticketSlaService;
    @Autowired private DeliveryExceptionTicketLinkListener linkListener;
    @Autowired private EventOutboxMapper outboxMapper;

    private Long ticketId;

    @BeforeEach
    void setUp() {
        TenantContext.set(TENANT);
        cleanup();
    }

    @AfterEach
    void tearDown() {
        cleanup();
        TenantContext.clear();
    }

    @Test
    @DisplayName("URGENT 工单按 V73 配置落 deadline；解决超时 scan → 置位+SLA_BREACH 日志+自动升级+事件；二次 scan 幂等")
    void slaTiming_autoEscalate_andScanIdempotent() {
        CrmTicketDtos.View created = ticketService.create(TENANT, OPERATOR,
                new CrmTicketDtos.CreateRequest(TITLE_PREFIX + "-超时", "SLA 链路", "COMPLAINT",
                        "PHONE", "URGENT", 42L, null, null));
        ticketId = created.id();

        assertThat(created.slaResponseDeadline()).isNotNull();
        assertThat(created.slaResolveDeadline()).isNotNull();
        long gapMinutes = Duration.between(created.slaResponseDeadline(),
                created.slaResolveDeadline()).toMinutes();
        assertThat(gapMinutes).isEqualTo(180); // URGENT 60/240

        // 人工老化解决时限（响应时限未过 → 仅解决超时分支；DB 时钟与扫描判定同源）
        jdbc.update("UPDATE t_crm_ticket SET sla_resolve_deadline = DATE_ADD(NOW(3), INTERVAL -1 HOUR) "
                + "WHERE id=?", ticketId);

        assertThat(ticketSlaService.scan()).isEqualTo(1);

        Integer breached = jdbc.queryForObject(
                "SELECT sla_resolve_breached FROM t_crm_ticket WHERE id=?", Integer.class, ticketId);
        assertThat(breached).isEqualTo(1);
        Integer escalated = jdbc.queryForObject(
                "SELECT escalated FROM t_crm_ticket WHERE id=?", Integer.class, ticketId);
        assertThat(escalated).isEqualTo(1);
        Integer level = jdbc.queryForObject(
                "SELECT escalation_level FROM t_crm_ticket WHERE id=?", Integer.class, ticketId);
        assertThat(level).isEqualTo(1);
        Integer breachLogs = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_crm_ticket_log WHERE ticket_id=? AND action='SLA_BREACH'",
                Integer.class, ticketId);
        assertThat(breachLogs).isEqualTo(1);

        awaitOutboxEscalatedDone();

        // 二次扫描幂等：无新增处理
        assertThat(ticketSlaService.scan()).isZero();
        Integer breachLogsAfter = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_crm_ticket_log WHERE ticket_id=? AND action='SLA_BREACH'",
                Integer.class, ticketId);
        assertThat(breachLogsAfter).isEqualTo(1);
    }

    @Test
    @DisplayName("exception.escalated 联动建单：exceptionId/orderId/priority(HIGH) 勾稽；重复发布不重复建单")
    void exceptionEscalation_createsLinkedTicket_idempotent() {
        seedException();
        ExceptionEscalatedEvent event = new ExceptionEscalatedEvent(
                TENANT, EXCEPTION_ID, "L1", "L2", "HIGH", 150L, "cs_sup");

        linkListener.onExceptionEscalated(event);

        CrmTicket linked = ticketMapper.selectOne(new LambdaQueryWrapper<CrmTicket>()
                .eq(CrmTicket::getTenantId, TENANT)
                .eq(CrmTicket::getExceptionId, EXCEPTION_ID));
        assertThat(linked).isNotNull();
        assertThat(linked.getTitle()).contains(String.valueOf(EXCEPTION_ID));
        assertThat(linked.getTicketType()).isEqualTo("COMPLAINT");
        assertThat(linked.getSource()).isEqualTo("OTHER");
        assertThat(linked.getPriority()).isEqualTo("HIGH");
        assertThat(linked.getOrderId()).isEqualTo(ORDER_ID);
        assertThat(linked.getEscalated()).isFalse();
        // 联动建单同样落 SLA deadline（create 钩子）
        assertThat(linked.getSlaResolveDeadline()).isNotNull();

        // 重复发布 → 幂等不重复建
        linkListener.onExceptionEscalated(event);
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_crm_ticket WHERE tenant_id=? AND exception_id=?",
                Integer.class, TENANT, EXCEPTION_ID);
        assertThat(count).isEqualTo(1);
    }

    // --- helpers ---

    private void seedException() {
        jdbc.update("INSERT INTO wms_delivery_exception (id, tenant_id, order_id, type, status, "
                        + "description, deleted, version, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 'DAMAGE', 'OPEN', 'SLA IT 异常', 0, 1, NOW(), NOW())",
                EXCEPTION_ID, TENANT, ORDER_ID);
    }

    private void awaitOutboxEscalatedDone() {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < deadline) {
            List<EventOutbox> rows = outboxMapper.selectList(new LambdaQueryWrapper<EventOutbox>()
                    .eq(EventOutbox::getAggregateType, "CRM_TICKET")
                    .eq(EventOutbox::getAggregateId, String.valueOf(ticketId))
                    .eq(EventOutbox::getEventType, "crm.ticket.escalated"));
            if (!rows.isEmpty() && rows.stream().allMatch(r ->
                    OutboxStatus.DONE.name().equals(r.getStatus())
                            || OutboxStatus.DEAD_LETTER.name().equals(r.getStatus()))) {
                assertThat(rows).as("升级事件不能进死信")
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
        throw new IllegalStateException("outbox 超时未见 crm.ticket.escalated 全部 DONE: ticketId=" + ticketId);
    }

    private void cleanup() {
        String like = TITLE_PREFIX + "%";
        jdbc.update("DELETE FROM t_event_outbox WHERE aggregate_type='CRM_TICKET' "
                + "AND aggregate_id IN (SELECT CAST(id AS CHAR) FROM t_crm_ticket "
                + "WHERE tenant_id=? AND title LIKE ?)", TENANT, like);
        jdbc.update("DELETE FROM t_crm_ticket_log WHERE tenant_id=? AND ticket_id IN "
                + "(SELECT id FROM t_crm_ticket WHERE tenant_id=? AND title LIKE ?)", TENANT, TENANT, like);
        jdbc.update("DELETE FROM t_crm_ticket WHERE tenant_id=? AND (title LIKE ? OR exception_id=?)",
                TENANT, like, EXCEPTION_ID);
        jdbc.update("DELETE FROM wms_delivery_exception WHERE id=?", EXCEPTION_ID);
    }
}
