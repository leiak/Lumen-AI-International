package com.lumen.cs.service;

import com.lumen.cs.dto.CrmTicketDtos;
import com.lumen.cs.entity.CrmTicket;
import com.lumen.cs.entity.CrmTicketLog;
import com.lumen.cs.mapper.CrmTicketLogMapper;
import com.lumen.cs.mapper.CrmTicketMapper;
import com.lumen.cs.service.impl.TicketSlaServiceImpl;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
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
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 4.66 — 工单 SLA 超时扫描：breach 置位 / SLA_BREACH 日志 / 首次自动升级。 */
@ExtendWith(MockitoExtension.class)
@DisplayName("TicketSlaService 单元测试 (4.66)")
class TicketSlaServiceTest {

    private static final long TENANT = 1L;
    private static final long TICKET_ID = 500L;

    @Mock private CrmTicketMapper ticketMapper;
    @Mock private CrmTicketLogMapper logMapper;
    @Mock private CrmTicketService ticketService;
    @Mock private com.lumen.cs.mapper.TicketSlaConfigMapper slaConfigMapper;

    private TicketSlaService service;

    /** 统一 DB 时钟：候选 deadline 相对该值老化。 */
    private static final LocalDateTime DB_NOW = LocalDateTime.of(2027, 1, 2, 12, 0, 0);

    @BeforeEach
    void setUp() {
        service = new TicketSlaServiceImpl(ticketMapper, logMapper, ticketService,
                slaConfigMapper, "1");
        org.mockito.Mockito.lenient().when(slaConfigMapper.selectDbNow()).thenReturn(DB_NOW);
    }

    private CrmTicket ticket(String status, boolean escalated,
                             LocalDateTime responseDeadline, boolean responseBreached,
                             LocalDateTime resolveDeadline, boolean resolveBreached,
                             LocalDateTime assignedAt) {
        CrmTicket t = new CrmTicket();
        t.setTenantId(TENANT);
        t.setId(TICKET_ID);
        t.setTicketNo("TK20270102-0001");
        t.setStatus(status);
        t.setEscalated(escalated);
        t.setSlaResponseDeadline(responseDeadline);
        t.setSlaResponseBreached(responseBreached);
        t.setSlaResolveDeadline(resolveDeadline);
        t.setSlaResolveBreached(resolveBreached);
        t.setAssignedAt(assignedAt);
        return t;
    }

    private void stubCandidates(CrmTicket... tickets) {
        when(ticketMapper.selectList(any(Wrapper.class))).thenReturn(List.of(tickets));
        when(ticketMapper.update(any(CrmTicket.class), any(Wrapper.class))).thenReturn(1);
        when(logMapper.insert(any(CrmTicketLog.class))).thenReturn(1);
    }

    @Test
    @DisplayName("解决超时 + 未升级 → 置位 + SLA_BREACH 日志 + 自动升级一次")
    void scan_resolveBreach_escalatesOnce() {
        LocalDateTime past = DB_NOW.minusHours(2);
        stubCandidates(ticket("IN_PROGRESS", false, null, false, past, false, DB_NOW));

        int processed = service.scan();

        assertThat(processed).isEqualTo(1);
        ArgumentCaptor<CrmTicket> upd = ArgumentCaptor.forClass(CrmTicket.class);
        verify(ticketMapper).update(upd.capture(), any(Wrapper.class));
        assertThat(upd.getValue().getSlaResolveBreached()).isTrue();
        assertThat(upd.getValue().getSlaResponseBreached()).isNull();
        ArgumentCaptor<CrmTicketLog> log = ArgumentCaptor.forClass(CrmTicketLog.class);
        verify(logMapper).insert(log.capture());
        assertThat(log.getValue().getAction()).isEqualTo("SLA_BREACH");
        verify(ticketService).escalate(eq(TENANT), eq(TICKET_ID), isNull(),
                eq(new CrmTicketDtos.EscalateRequest("SLA 超时自动升级")));
    }

    @Test
    @DisplayName("响应超时（未分派）→ 仅置响应标记；已升级 → 不再升级")
    void scan_responseBreach_andAlreadyEscalated() {
        LocalDateTime past = DB_NOW.minusMinutes(90);
        stubCandidates(ticket("NEW", true, past, false, null, false, null));

        int processed = service.scan();

        assertThat(processed).isEqualTo(1);
        ArgumentCaptor<CrmTicket> upd = ArgumentCaptor.forClass(CrmTicket.class);
        verify(ticketMapper).update(upd.capture(), any(Wrapper.class));
        assertThat(upd.getValue().getSlaResponseBreached()).isTrue();
        verify(ticketService, never()).escalate(any(), any(), any(), any());
    }

    @Test
    @DisplayName("响应+解决双超时 → 两条 SLA_BREACH 日志，仅升级一次")
    void scan_bothBreaches_twoLogs_oneEscalate() {
        LocalDateTime past = DB_NOW.minusHours(5);
        stubCandidates(ticket("ASSIGNED", false, past, false, past, false, null));

        service.scan();

        verify(logMapper, times(2)).insert(any(CrmTicketLog.class));
        verify(ticketService, times(1)).escalate(any(), any(), any(), any());
    }

    @Test
    @DisplayName("无候选工单 → 零写入")
    void scan_noCandidates_noWrites() {
        when(ticketMapper.selectList(any(Wrapper.class))).thenReturn(List.of());

        assertThat(service.scan()).isZero();
        verify(ticketMapper, never()).update(any(CrmTicket.class), any(Wrapper.class));
        verify(logMapper, never()).insert(any(CrmTicketLog.class));
        verify(ticketService, never()).escalate(any(), any(), any(), any());
    }

    @Test
    @DisplayName("条件更新竞态（affected=0）→ 跳过该工单不写日志不升级")
    void scan_updateRace_skips() {
        LocalDateTime past = DB_NOW.minusHours(2);
        when(ticketMapper.selectList(any(Wrapper.class)))
                .thenReturn(List.of(ticket("IN_PROGRESS", false, null, false, past, false, DB_NOW)));
        when(ticketMapper.update(any(CrmTicket.class), any(Wrapper.class))).thenReturn(0);

        assertThat(service.scan()).isZero();
        verify(logMapper, never()).insert(any(CrmTicketLog.class));
        verify(ticketService, never()).escalate(any(), any(), any(), any());
    }

    @Test
    @DisplayName("租户查询异常被吞掉，scan 不上抛（调度器语义）")
    void scan_tenantFailure_swallowed() {
        when(ticketMapper.selectList(any(Wrapper.class))).thenThrow(new RuntimeException("db down"));

        assertThatCode(() -> service.scan()).doesNotThrowAnyException();
    }
}
