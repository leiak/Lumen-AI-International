package com.lumen.integration;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.common.tenant.TenantContext;
import com.lumen.cs.dto.CrmTicketDtos;
import com.lumen.cs.service.CrmTicketService;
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

import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** 4.61 — CRM 工单事件经真实 outbox 派发：7 个事件全部 DONE、无死信。 */
@DisplayName("CRM Ticket Outbox IT (4.61)")
@TestPropertySource(properties = "lumen.outbox.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CrmTicketOutboxIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final long OPERATOR = 1L;
    private static final String RUN = UUID.randomUUID().toString().substring(0, 8);
    private static final String TITLE_PREFIX = "OUTBOX-461-" + RUN;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private EventOutboxMapper outboxMapper;
    @Autowired private CrmTicketService ticketService;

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
    @DisplayName("create→assign→start→escalate→resolve→rate→close：7 个事件 outbox 全 DONE 且无死信")
    void ticketEvents_dispatchWithoutDeadLetter() {
        CrmTicketDtos.View created = ticketService.create(TENANT, OPERATOR,
                new CrmTicketDtos.CreateRequest(TITLE_PREFIX + "-事件", "outbox 链路", "COMPLAINT",
                        "PHONE", "URGENT", 42L, 11L, null));
        ticketId = created.id();
        assertThat(ticketId).isNotNull();

        ticketService.assign(TENANT, ticketId, OPERATOR, new CrmTicketDtos.AssignRequest(OPERATOR));
        ticketService.start(TENANT, ticketId, OPERATOR);
        ticketService.escalate(TENANT, ticketId, OPERATOR, new CrmTicketDtos.EscalateRequest("客户催办"));
        ticketService.resolve(TENANT, ticketId, OPERATOR, new CrmTicketDtos.ResolveRequest("已处理"));
        ticketService.rate(TENANT, ticketId, OPERATOR, new CrmTicketDtos.RateRequest(5, "满意"));
        ticketService.close(TENANT, ticketId, OPERATOR);

        awaitOutboxDone();

        List<EventOutbox> rows = outboxMapper.selectList(new LambdaQueryWrapper<EventOutbox>()
                .eq(EventOutbox::getAggregateType, "CRM_TICKET")
                .eq(EventOutbox::getAggregateId, String.valueOf(ticketId)));
        assertThat(rows).hasSize(7);
        assertThat(rows).allMatch(r -> OutboxStatus.DONE.name().equals(r.getStatus()));
    }

    private void awaitOutboxDone() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < deadline) {
            List<EventOutbox> rows = outboxMapper.selectList(new LambdaQueryWrapper<EventOutbox>()
                    .eq(EventOutbox::getAggregateType, "CRM_TICKET")
                    .eq(EventOutbox::getAggregateId, String.valueOf(ticketId)));
            if (rows.size() >= 7 && rows.stream().allMatch(r -> {
                String status = r.getStatus();
                return OutboxStatus.DONE.name().equals(status)
                        || OutboxStatus.DEAD_LETTER.name().equals(status);
            })) {
                assertThat(rows).as("CRM 工单事件不能进死信")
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
        List<EventOutbox> rows = outboxMapper.selectList(new LambdaQueryWrapper<EventOutbox>()
                .eq(EventOutbox::getAggregateType, "CRM_TICKET")
                .eq(EventOutbox::getAggregateId, String.valueOf(ticketId)));
        assertThat(rows).as("outbox 超时未全部 DONE").hasSize(7);
    }

    private void cleanup() {
        if (ticketId != null) {
            jdbc.update("DELETE FROM t_event_outbox WHERE aggregate_type='CRM_TICKET' AND aggregate_id=?",
                    String.valueOf(ticketId));
            jdbc.update("DELETE FROM t_crm_ticket_log WHERE ticket_id=?", ticketId);
            jdbc.update("DELETE FROM t_crm_ticket WHERE id=?", ticketId);
        }
        String like = TITLE_PREFIX + "%";
        jdbc.update("DELETE FROM t_event_outbox WHERE aggregate_type='CRM_TICKET' "
                + "AND aggregate_id IN (SELECT CAST(id AS CHAR) FROM t_crm_ticket "
                + "WHERE tenant_id=1 AND title LIKE ?)", like);
        jdbc.update("DELETE FROM t_crm_ticket_log WHERE ticket_id IN "
                + "(SELECT id FROM t_crm_ticket WHERE tenant_id=1 AND title LIKE ?)", like);
        jdbc.update("DELETE FROM t_crm_ticket WHERE tenant_id=1 AND title LIKE ?", like);
    }
}
