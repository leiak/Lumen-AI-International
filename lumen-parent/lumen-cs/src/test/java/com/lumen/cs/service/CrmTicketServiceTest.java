package com.lumen.cs.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lumen.common.api.PageResult;
import com.lumen.cs.dto.CrmTicketDtos;
import com.lumen.cs.entity.CrmTicket;
import com.lumen.cs.entity.CrmTicketLog;
import com.lumen.cs.entity.CsTicketUserRow;
import com.lumen.cs.exception.CsErrorCode;
import com.lumen.cs.exception.CsException;
import com.lumen.cs.mapper.CrmTicketLogMapper;
import com.lumen.cs.mapper.CrmTicketMapper;
import com.lumen.cs.mapper.CsTicketUserMapper;
import com.lumen.cs.service.impl.CrmTicketServiceImpl;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.numbering.service.NumberGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("CrmTicketService 单元测试 (4.61)")
class CrmTicketServiceTest {

    private static final long TENANT = 1L;
    private static final long OPERATOR = 1L;
    private static final long TICKET_ID = 500L;

    @Mock private CrmTicketMapper ticketMapper;
    @Mock private CrmTicketLogMapper logMapper;
    @Mock private CsTicketUserMapper userMapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private StateMachineEngine stateMachineEngine;
    @Mock private EventBus eventBus;
    @Mock private com.lumen.cs.service.impl.TicketSlaPolicy ticketSlaPolicy;

    private CrmTicketService service;

    @BeforeEach
    void setUp() {
        service = new CrmTicketServiceImpl(ticketMapper, logMapper, userMapper,
                numberGenerator, stateMachineEngine, eventBus, ticketSlaPolicy);
        lenient().when(userMapper.selectUser(eq(TENANT), eq(OPERATOR)))
                .thenReturn(user(OPERATOR, "admin", "超级管理员"));
        lenient().when(ticketMapper.insert(any(CrmTicket.class))).thenAnswer(inv -> {
            CrmTicket t = inv.getArgument(0);
            if (t.getId() == null) {
                t.setId(TICKET_ID);
            }
            return 1;
        });
        lenient().when(logMapper.insert(any(CrmTicketLog.class))).thenAnswer(inv -> {
            CrmTicketLog log = inv.getArgument(0);
            if (log.getId() == null) {
                log.setId(900L);
            }
            return 1;
        });
        lenient().when(ticketMapper.update(any(), any())).thenReturn(1);
        lenient().when(numberGenerator.generate("CRM_TICKET")).thenReturn("TK20270101-0001");
    }

    // ---------- create ----------

    @Test
    void create_generatesNoAndDefaults() {
        CrmTicketDtos.CreateRequest req = new CrmTicketDtos.CreateRequest(
                "货损投诉", "箱内货物破损", null, null, null, 42L, 11L, null);

        CrmTicketDtos.View view = service.create(TENANT, OPERATOR, req);

        assertThat(view.id()).isEqualTo(TICKET_ID);
        assertThat(view.ticketNo()).isEqualTo("TK20270101-0001");
        assertThat(view.title()).isEqualTo("货损投诉");
        assertThat(view.ticketType()).isEqualTo("OTHER");
        assertThat(view.source()).isEqualTo("PHONE");
        assertThat(view.priority()).isEqualTo("NORMAL");
        assertThat(view.status()).isEqualTo("NEW");
        assertThat(view.escalated()).isFalse();
        assertThat(view.escalationLevel()).isZero();
        assertThat(view.customerId()).isEqualTo(42L);
        assertThat(view.orderId()).isEqualTo(11L);
        assertThat(view.createdBy()).isEqualTo(OPERATOR);
        assertThat(view.createdByName()).isEqualTo("超级管理员");
        assertThat(view.logs()).hasSize(1);
        assertThat(view.logs().get(0).action()).isEqualTo("CREATE");
        assertThat(view.logs().get(0).toStatus()).isEqualTo("NEW");

        ArgumentCaptor<CrmTicket> cap = ArgumentCaptor.forClass(CrmTicket.class);
        verify(ticketMapper).insert(cap.capture());
        assertThat(cap.getValue().getStatus()).isEqualTo("NEW");
        assertThat(cap.getValue().getTicketNo()).isEqualTo("TK20270101-0001");
        ArgumentCaptor<com.lumen.cs.event.CrmTicketEvent> ev = ArgumentCaptor.forClass(com.lumen.cs.event.CrmTicketEvent.class);
        verify(eventBus).publish(ev.capture());
        assertThat(ev.getValue().eventType()).isEqualTo("crm.ticket.created");
        // 4.66：create 钩子按租户+优先级回填 SLA deadline
        verify(ticketSlaPolicy).apply(eq(TENANT), any(CrmTicket.class));
    }

    @Test
    void create_invalidEnumsRejected() {
        CrmTicketDtos.CreateRequest badType = new CrmTicketDtos.CreateRequest(
                "标题", null, "BAD", null, null, null, null, null);
        assertThatThrownBy(() -> service.create(TENANT, OPERATOR, badType))
                .isInstanceOfSatisfying(CsException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CsErrorCode.TICKET_INVALID_PARAM));

        CrmTicketDtos.CreateRequest badPriority = new CrmTicketDtos.CreateRequest(
                "标题", null, null, null, "ULTRA", null, null, null);
        assertThatThrownBy(() -> service.create(TENANT, OPERATOR, badPriority))
                .isInstanceOfSatisfying(CsException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CsErrorCode.TICKET_INVALID_PARAM));

        CrmTicketDtos.CreateRequest blankTitle = new CrmTicketDtos.CreateRequest(
                "  ", null, null, null, null, null, null, null);
        assertThatThrownBy(() -> service.create(TENANT, OPERATOR, blankTitle))
                .isInstanceOfSatisfying(CsException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CsErrorCode.TICKET_INVALID_PARAM));
    }

    // ---------- assign ----------

    @Test
    void assign_newTicket_movesToAssigned() {
        when(ticketMapper.selectOne(any())).thenReturn(ticket("NEW"));
        when(userMapper.selectUser(TENANT, 2L)).thenReturn(user(2L, "agent", "客服小王"));

        CrmTicketDtos.View view = service.assign(TENANT, TICKET_ID, OPERATOR,
                new CrmTicketDtos.AssignRequest(2L));

        assertThat(view.status()).isEqualTo("ASSIGNED");
        assertThat(view.assigneeId()).isEqualTo(2L);
        assertThat(view.assigneeName()).isEqualTo("客服小王");
        assertThat(view.assignedAt()).isNotNull();
        verify(stateMachineEngine).assertTransition("CRM_TICKET", "NEW", "ASSIGNED");
        assertThat(view.logs()).hasSize(1);
        assertThat(view.logs().get(0).action()).isEqualTo("ASSIGN");
        assertThat(view.logs().get(0).fromStatus()).isEqualTo("NEW");
        assertThat(view.logs().get(0).toStatus()).isEqualTo("ASSIGNED");

        ArgumentCaptor<com.lumen.cs.event.CrmTicketEvent> ev = ArgumentCaptor.forClass(com.lumen.cs.event.CrmTicketEvent.class);
        verify(eventBus).publish(ev.capture());
        assertThat(ev.getValue().eventType()).isEqualTo("crm.ticket.assigned");
    }

    @Test
    void assign_unknownAssigneeRejected() {
        when(ticketMapper.selectOne(any())).thenReturn(ticket("NEW"));
        when(userMapper.selectUser(TENANT, 999L)).thenReturn(null);

        assertThatThrownBy(() -> service.assign(TENANT, TICKET_ID, OPERATOR,
                new CrmTicketDtos.AssignRequest(999L)))
                .isInstanceOfSatisfying(CsException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CsErrorCode.TICKET_INVALID_PARAM));
        verify(stateMachineEngine, never()).assertTransition(any(), any(), any());
    }

    @Test
    void assign_reassignInProgress_keepsStatus() {
        CrmTicket row = ticket("IN_PROGRESS");
        row.setAssigneeId(2L);
        when(ticketMapper.selectOne(any())).thenReturn(row);
        when(userMapper.selectUser(TENANT, 3L)).thenReturn(user(3L, "lead", "主管老李"));

        CrmTicketDtos.View view = service.assign(TENANT, TICKET_ID, OPERATOR,
                new CrmTicketDtos.AssignRequest(3L));

        assertThat(view.status()).isEqualTo("IN_PROGRESS");
        assertThat(view.assigneeId()).isEqualTo(3L);
        assertThat(view.assigneeName()).isEqualTo("主管老李");
        verify(stateMachineEngine, never()).assertTransition(any(), any(), any());
        assertThat(view.logs().get(0).action()).isEqualTo("ASSIGN");
        assertThat(view.logs().get(0).fromStatus()).isEqualTo("IN_PROGRESS");
        assertThat(view.logs().get(0).toStatus()).isEqualTo("IN_PROGRESS");
    }

    @Test
    void assign_fromClosedRejected() {
        when(ticketMapper.selectOne(any())).thenReturn(ticket("CLOSED"));

        assertThatThrownBy(() -> service.assign(TENANT, TICKET_ID, OPERATOR,
                new CrmTicketDtos.AssignRequest(2L)))
                .isInstanceOfSatisfying(CsException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CsErrorCode.TICKET_STATE_TRANSITION_INVALID));
    }

    // ---------- start / resolve / close ----------

    @Test
    void start_fromAssigned_setsStartedAt() {
        when(ticketMapper.selectOne(any())).thenReturn(ticket("ASSIGNED"));

        CrmTicketDtos.View view = service.start(TENANT, TICKET_ID, OPERATOR);

        assertThat(view.status()).isEqualTo("IN_PROGRESS");
        assertThat(view.startedAt()).isNotNull();
        verify(stateMachineEngine).assertTransition("CRM_TICKET", "ASSIGNED", "IN_PROGRESS");
        assertThat(view.logs().get(0).action()).isEqualTo("START");
        ArgumentCaptor<com.lumen.cs.event.CrmTicketEvent> ev = ArgumentCaptor.forClass(com.lumen.cs.event.CrmTicketEvent.class);
        verify(eventBus).publish(ev.capture());
        assertThat(ev.getValue().eventType()).isEqualTo("crm.ticket.started");
    }

    @Test
    void start_whenNotAssignedRejected() {
        when(ticketMapper.selectOne(any())).thenReturn(ticket("NEW"));

        assertThatThrownBy(() -> service.start(TENANT, TICKET_ID, OPERATOR))
                .isInstanceOfSatisfying(CsException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CsErrorCode.TICKET_STATE_TRANSITION_INVALID));
        verify(stateMachineEngine, never()).assertTransition(any(), any(), any());
    }

    @Test
    void resolve_requiresResolution() {
        when(ticketMapper.selectOne(any())).thenReturn(ticket("IN_PROGRESS"));

        assertThatThrownBy(() -> service.resolve(TENANT, TICKET_ID, OPERATOR,
                new CrmTicketDtos.ResolveRequest("  ")))
                .isInstanceOfSatisfying(CsException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CsErrorCode.TICKET_INVALID_PARAM));
    }

    @Test
    void resolve_ok() {
        when(ticketMapper.selectOne(any())).thenReturn(ticket("IN_PROGRESS"));

        CrmTicketDtos.View view = service.resolve(TENANT, TICKET_ID, OPERATOR,
                new CrmTicketDtos.ResolveRequest("已退款并致歉"));

        assertThat(view.status()).isEqualTo("RESOLVED");
        assertThat(view.resolution()).isEqualTo("已退款并致歉");
        assertThat(view.resolvedAt()).isNotNull();
        assertThat(view.logs().get(0).action()).isEqualTo("RESOLVE");
        assertThat(view.logs().get(0).content()).isEqualTo("已退款并致歉");
    }

    @Test
    void close_fromResolved_setsClosedAt() {
        when(ticketMapper.selectOne(any())).thenReturn(ticket("RESOLVED"));

        CrmTicketDtos.View view = service.close(TENANT, TICKET_ID, OPERATOR);

        assertThat(view.status()).isEqualTo("CLOSED");
        assertThat(view.closedAt()).isNotNull();
        assertThat(view.logs().get(0).action()).isEqualTo("CLOSE");
        ArgumentCaptor<com.lumen.cs.event.CrmTicketEvent> ev = ArgumentCaptor.forClass(com.lumen.cs.event.CrmTicketEvent.class);
        verify(eventBus).publish(ev.capture());
        assertThat(ev.getValue().eventType()).isEqualTo("crm.ticket.closed");
    }

    // ---------- cancel ----------

    @Test
    void cancel_fromNew_setsCancelReason() {
        when(ticketMapper.selectOne(any())).thenReturn(ticket("NEW"));

        CrmTicketDtos.View view = service.cancel(TENANT, TICKET_ID, OPERATOR,
                new CrmTicketDtos.CancelRequest("重复提交"));

        assertThat(view.status()).isEqualTo("CANCELLED");
        assertThat(view.cancelReason()).isEqualTo("重复提交");
        assertThat(view.cancelledAt()).isNotNull();
        assertThat(view.logs().get(0).action()).isEqualTo("CANCEL");
        assertThat(view.logs().get(0).content()).isEqualTo("重复提交");
    }

    @Test
    void cancel_fromResolvedRejected() {
        when(ticketMapper.selectOne(any())).thenReturn(ticket("RESOLVED"));

        assertThatThrownBy(() -> service.cancel(TENANT, TICKET_ID, OPERATOR,
                new CrmTicketDtos.CancelRequest("撤销")))
                .isInstanceOfSatisfying(CsException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CsErrorCode.TICKET_STATE_TRANSITION_INVALID));
    }

    // ---------- escalate ----------

    @Test
    void escalate_incrementsLevelAndPublishes() {
        when(ticketMapper.selectOne(any())).thenReturn(ticket("NEW"));

        CrmTicketDtos.View view = service.escalate(TENANT, TICKET_ID, OPERATOR,
                new CrmTicketDtos.EscalateRequest("客户多次催办"));

        assertThat(view.escalationLevel()).isEqualTo(1);
        assertThat(view.escalated()).isTrue();
        assertThat(view.status()).isEqualTo("NEW");
        assertThat(view.logs().get(0).action()).isEqualTo("ESCALATE");
        assertThat(view.logs().get(0).content()).isEqualTo("客户多次催办");
        ArgumentCaptor<com.lumen.cs.event.CrmTicketEvent> ev = ArgumentCaptor.forClass(com.lumen.cs.event.CrmTicketEvent.class);
        verify(eventBus).publish(ev.capture());
        assertThat(ev.getValue().eventType()).isEqualTo("crm.ticket.escalated");
    }

    @Test
    void escalate_atLimitRejected() {
        CrmTicket row = ticket("IN_PROGRESS");
        row.setEscalationLevel(3);
        row.setEscalated(true);
        when(ticketMapper.selectOne(any())).thenReturn(row);

        assertThatThrownBy(() -> service.escalate(TENANT, TICKET_ID, OPERATOR,
                new CrmTicketDtos.EscalateRequest("再升级")))
                .isInstanceOfSatisfying(CsException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CsErrorCode.TICKET_ESCALATION_LIMIT));
    }

    // ---------- rate ----------

    @Test
    void rate_onResolved_recordsSatisfaction() {
        when(ticketMapper.selectOne(any())).thenReturn(ticket("RESOLVED"));

        CrmTicketDtos.View view = service.rate(TENANT, TICKET_ID, OPERATOR,
                new CrmTicketDtos.RateRequest(5, "处理很及时"));

        assertThat(view.satisfactionRating()).isEqualTo(5);
        assertThat(view.satisfactionComment()).isEqualTo("处理很及时");
        assertThat(view.ratedAt()).isNotNull();
        assertThat(view.logs().get(0).action()).isEqualTo("RATE");
        ArgumentCaptor<com.lumen.cs.event.CrmTicketEvent> ev = ArgumentCaptor.forClass(com.lumen.cs.event.CrmTicketEvent.class);
        verify(eventBus).publish(ev.capture());
        assertThat(ev.getValue().eventType()).isEqualTo("crm.ticket.rated");
    }

    @Test
    void rate_twiceRejected() {
        CrmTicket row = ticket("CLOSED");
        row.setSatisfactionRating(4);
        row.setRatedAt(LocalDateTime.now());
        when(ticketMapper.selectOne(any())).thenReturn(row);

        assertThatThrownBy(() -> service.rate(TENANT, TICKET_ID, OPERATOR,
                new CrmTicketDtos.RateRequest(5, null)))
                .isInstanceOfSatisfying(CsException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CsErrorCode.TICKET_ALREADY_RATED));
    }

    @Test
    void rate_outOfRangeRejected() {
        when(ticketMapper.selectOne(any())).thenReturn(ticket("RESOLVED"));

        assertThatThrownBy(() -> service.rate(TENANT, TICKET_ID, OPERATOR,
                new CrmTicketDtos.RateRequest(6, null)))
                .isInstanceOfSatisfying(CsException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CsErrorCode.TICKET_INVALID_PARAM));
    }

    // ---------- comment ----------

    @Test
    void comment_appendsLog() {
        when(ticketMapper.selectOne(any())).thenReturn(ticket("IN_PROGRESS"));

        CrmTicketDtos.View view = service.comment(TENANT, TICKET_ID, OPERATOR,
                new CrmTicketDtos.CommentRequest("已电话联系客户"));

        assertThat(view.logs()).hasSize(1);
        assertThat(view.logs().get(0).action()).isEqualTo("COMMENT");
        assertThat(view.logs().get(0).content()).isEqualTo("已电话联系客户");
        assertThat(view.logs().get(0).operatorName()).isEqualTo("超级管理员");
        verify(eventBus, never()).publish(any());
    }

    // ---------- page / get / assignees ----------

    @Test
    void page_filtersAndMapsRows() {
        Page<CrmTicket> page = new Page<>(1, 20);
        page.setRecords(List.of(ticket("NEW")));
        page.setTotal(1);
        when(ticketMapper.selectPage(any(), any())).thenReturn(page);

        PageResult<CrmTicketDtos.View> result = service.page(TENANT, null, "NEW", "HIGH",
                "COMPLAINT", 2L, "货损", 1, 20);

        assertThat(result.getTotal()).isEqualTo(1);
        assertThat(result.getRecords()).hasSize(1);
        assertThat(result.getRecords().get(0).ticketNo()).isEqualTo("TK20270101-0001");
        assertThat(result.getRecords().get(0).status()).isEqualTo("NEW");
        assertThat(result.getRecords().get(0).logs()).isEmpty();
    }

    @Test
    void page_customerScope_mapsRows() {
        // 4.64 门户范围：customerId 非 null 时条件更新由 IT 覆盖 SQL 语义，
        // 单测仅钉签名流转与映射（mapper mock 不渲染 SQL）。
        Page<CrmTicket> page = new Page<>(1, 20);
        page.setRecords(List.of(ticket("RESOLVED")));
        page.setTotal(1);
        when(ticketMapper.selectPage(any(), any())).thenReturn(page);

        PageResult<CrmTicketDtos.View> scoped = service.page(TENANT, 42L, null, null,
                null, null, null, 1, 20);
        assertThat(scoped.getTotal()).isEqualTo(1);
        assertThat(scoped.getRecords().get(0).status()).isEqualTo("RESOLVED");
        assertThat(scoped.getRecords().get(0).logs()).isEmpty();

        PageResult<CrmTicketDtos.View> unscoped = service.page(TENANT, null, null, null,
                null, null, null, 1, 20);
        assertThat(unscoped.getTotal()).isEqualTo(1);
    }

    @Test
    void get_includesLogsOrdered() {
        when(ticketMapper.selectOne(any())).thenReturn(ticket("ASSIGNED"));
        CrmTicketLog l1 = log("CREATE", "NEW", "NEW", LocalDateTime.now().minusMinutes(5));
        CrmTicketLog l2 = log("ASSIGN", "NEW", "ASSIGNED", LocalDateTime.now());
        when(logMapper.selectList(any())).thenReturn(List.of(l1, l2));

        CrmTicketDtos.View view = service.get(TENANT, TICKET_ID);

        assertThat(view.logs()).hasSize(2);
        assertThat(view.logs().get(0).action()).isEqualTo("CREATE");
        assertThat(view.logs().get(1).action()).isEqualTo("ASSIGN");
        assertThat(view.logs().get(1).operatorName()).isEqualTo("超级管理员");
    }

    @Test
    void get_missingRejected() {
        when(ticketMapper.selectOne(any())).thenReturn(null);

        assertThatThrownBy(() -> service.get(TENANT, 999L))
                .isInstanceOfSatisfying(CsException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CsErrorCode.TICKET_NOT_FOUND));
    }

    @Test
    void listAssignees_mapsDisplayName() {
        CsTicketUserRow a = user(1L, "admin", "超级管理员");
        CsTicketUserRow b = user(2L, "agent", null);
        when(userMapper.selectAssignableUsers(TENANT)).thenReturn(List.of(a, b));

        List<CrmTicketDtos.AssigneeView> list = service.listAssignees(TENANT);

        assertThat(list).hasSize(2);
        assertThat(list.get(0).displayName()).isEqualTo("超级管理员");
        assertThat(list.get(1).displayName()).isEqualTo("agent");
    }

    // ---------- helpers ----------

    private static CrmTicket ticket(String status) {
        CrmTicket t = new CrmTicket();
        t.setId(TICKET_ID);
        t.setTenantId(TENANT);
        t.setTicketNo("TK20270101-0001");
        t.setTitle("货损投诉");
        t.setTicketType("COMPLAINT");
        t.setSource("PHONE");
        t.setPriority("NORMAL");
        t.setStatus(status);
        t.setEscalated(false);
        t.setEscalationLevel(0);
        return t;
    }

    private static CrmTicketLog log(String action, String from, String to, LocalDateTime at) {
        CrmTicketLog l = new CrmTicketLog();
        l.setId(1L);
        l.setTenantId(TENANT);
        l.setTicketId(TICKET_ID);
        l.setAction(action);
        l.setFromStatus(from);
        l.setToStatus(to);
        l.setOperatorId(OPERATOR);
        l.setOperatorName("超级管理员");
        l.setContent("x");
        l.setCreatedAt(at);
        return l;
    }

    private static CsTicketUserRow user(Long id, String username, String realName) {
        CsTicketUserRow u = new CsTicketUserRow();
        u.setId(id);
        u.setUsername(username);
        u.setRealName(realName);
        return u;
    }
}
