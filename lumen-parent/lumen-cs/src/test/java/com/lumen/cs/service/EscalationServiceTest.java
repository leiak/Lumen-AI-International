package com.lumen.cs.service;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lumen.cs.calculator.SlaCalculator;
import com.lumen.cs.calculator.TenantCalendar;
import com.lumen.cs.dto.CalendarDtos;
import com.lumen.cs.dto.EscalationDtos.SlaEventDto;
import com.lumen.cs.dto.HolidayDtos;
import com.lumen.cs.entity.SlaConfig;
import com.lumen.cs.entity.WmsDeliveryExceptionView;
import com.lumen.cs.mapper.CsUserRoleViewMapper;
import com.lumen.cs.mapper.SlaConfigMapper;
import com.lumen.cs.mapper.WmsDeliveryExceptionViewMapper;
import com.lumen.cs.service.impl.EscalationServiceImpl;
import com.lumen.cs.service.impl.SlaDefaultsProvisioner;
import com.lumen.cs.service.impl.SlaLevelResolver;
import com.lumen.common.tenant.TenantContext;
import com.lumen.dispatch.event.ExceptionEscalatedEvent;
import com.lumen.extension.outbox.EventBus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * EscalationService 单元测试 (Iteration 4.2 PR4).
 *
 * <p>覆盖:
 * <ul>
 *   <li>severity 派生 (DAMAGE → HIGH; OVERTIME/REJECTED → MEDIUM; ADDR_ERR → LOW;
 *       未知 type 跳过)</li>
 *   <li>level 判定走 {@code SlaLevelResolver} (handler 含 cs_supervisor → L2;
 *       普通 handler → L1)</li>
 *   <li>{@code scan()} 不超期 → 不写 t_sla_event / 不发 outbox</li>
 *   <li>{@code scan()} 超期 → 写 ESCALATED + 发 ExceptionEscalatedEvent</li>
 *   <li>{@code scan()} L3 (escalate_to_level=NULL) → 不升级</li>
 *   <li>{@code scan()} 没配 config → 不升级</li>
 *   <li>没 L1_RESPONDED → 用 createdAt 作为计时起点</li>
 *   <li>payload 序列化失败 → 不写事件、不发 outbox，且异常被记进日志</li>
 *   <li>{@code scan()} 对 {@code TenantContext} 是「借了要还」: 本来没有 ⇒ 扫完仍空;
 *       本来有 ⇒ 原样还回; 异常路径也还原</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("EscalationService 单元测试")
class EscalationServiceTest {

    /** 60 天前 — 任何 resolve_minutes 都会超期 (60 天 >> 4320 min max). */
    private static final LocalDateTime LONG_AGO = LocalDateTime.now().minusDays(60);

    @Mock private SlaConfigMapper configMapper;
    @Mock private WmsDeliveryExceptionViewMapper exceptionMapper;
    @Mock private BusinessCalendarService calendarService;
    @Mock private HolidayService holidayService;
    @Mock private SlaEventService slaEventService;
    @Mock private EventBus eventBus;
    @Mock private PlatformTransactionManager txManager;
    @Mock private CsUserRoleViewMapper csUserRoleViewMapper;
    @Mock private SlaDefaultsProvisioner provisioner;

    private final SlaCalculator calculator = new SlaCalculator();
    private final ObjectMapper objectMapper = new ObjectMapper();

    private EscalationServiceImpl service;
    private SlaLevelResolver levelResolver;

    @BeforeEach
    void setUp() {
        // 事务模板: getTransaction 返回简单 status; commit 默认 doNothing
        lenient().when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());

        // 真 resolver + mock mapper ⇒ 断言的是真实规则 (不是 mock 的返回值)
        levelResolver = new SlaLevelResolver(csUserRoleViewMapper);
        lenient().when(csUserRoleViewMapper.selectCsHandlers(anyLong())).thenReturn(List.of());

        service = new EscalationServiceImpl(
            configMapper, exceptionMapper, calculator,
            calendarService, holidayService, slaEventService,
            eventBus, objectMapper, txManager, levelResolver, provisioner, "1");

        // 默认日历: Mon-Fri 9-18 + 无节假日
        // ⚠ lenient: scan_provisionerThrows_restoresCallerTenantContext 里 provisioner 先抛,
        //   scanTenant 走不到 loadCalendar ⇒ 这两个 stub 在那一条里用不上 ⇒ strict stubs 会报
        //   UnnecessaryStubbing。其余 17 条都用得到。
        //   ⚠ 不能改成「在 exceptionMapper.selectOpenByTenant 处抛」——那样 loadCalendar 会先跑掉,
        //   日历 stub 反而被用上、就能保持 strict; 但那样就覆盖不到「最早的失败点」
        //   (provisioner 是 scanTenant 里的第一句), 异常路径的还原语义就少守了一档。
        //   现在为了覆盖最早的失败点, 这两个 stub 必须 lenient。
        lenient().when(calendarService.list(eq(1L), any())).thenReturn(new CalendarDtos.ListResponse(List.of(
            new CalendarDtos.GetResponse(1L, 1L, 1, java.time.LocalTime.of(9, 0), java.time.LocalTime.of(18, 0), null, null),
            new CalendarDtos.GetResponse(2L, 1L, 2, java.time.LocalTime.of(9, 0), java.time.LocalTime.of(18, 0), null, null),
            new CalendarDtos.GetResponse(3L, 1L, 3, java.time.LocalTime.of(9, 0), java.time.LocalTime.of(18, 0), null, null),
            new CalendarDtos.GetResponse(4L, 1L, 4, java.time.LocalTime.of(9, 0), java.time.LocalTime.of(18, 0), null, null),
            new CalendarDtos.GetResponse(5L, 1L, 5, java.time.LocalTime.of(9, 0), java.time.LocalTime.of(18, 0), null, null)
        ), 5L));
        lenient().when(holidayService.list(eq(1L), any())).thenReturn(new HolidayDtos.ListResponse(List.of(), 0L));

        // 默认: sla_event 写入成功 (新插入) → 调用方应发 outbox
        lenient().when(slaEventService.record(any(), any(), any(), any(), any(), any(), any()))
            .thenReturn(Optional.of(new SlaEventDto(
                1L, 1L, 100L, "ESCALATED", "L1", "HIGH",
                LocalDateTime.now(), "{}")));
    }

    @AfterEach
    void clearTenantContext() {
        // 本类有几条用例会往 TenantContext 里塞值 (借了要还的用例会把 999 留下)
        // ⇒ 每条用例结束后清干净, 免得留给后面的用例
        TenantContext.clear();
    }

    @Test
    @DisplayName("severity 派生: DAMAGE → HIGH")
    void deriveSeverity_damage_isHigh() {
        when(exceptionMapper.selectOpenByTenant(1L)).thenReturn(List.of(exception("DAMAGE", "OPEN", null, LONG_AGO)));
        when(configMapper.selectOne(any())).thenReturn(config("HIGH", "L1", 30, 240, "L2"));
        when(slaEventService.getLatestResponse(any(), any())).thenReturn(null);

        service.scan();

        verify(slaEventService).record(any(), any(), any(),
            eq("L1"), eq("HIGH"), any(), any());
    }

    @Test
    @DisplayName("severity 派生: OVERTIME → MEDIUM")
    void deriveSeverity_overtime_isMedium() {
        when(exceptionMapper.selectOpenByTenant(1L)).thenReturn(List.of(exception("OVERTIME", "OPEN", null, LONG_AGO)));
        when(configMapper.selectOne(any())).thenReturn(config("MEDIUM", "L1", 120, 1440, "L2"));
        when(slaEventService.getLatestResponse(any(), any())).thenReturn(null);

        service.scan();

        verify(slaEventService).record(any(), any(), any(),
            eq("L1"), eq("MEDIUM"), any(), any());
    }

    @Test
    @DisplayName("severity 派生: REJECTED → MEDIUM")
    void deriveSeverity_rejected_isMedium() {
        when(exceptionMapper.selectOpenByTenant(1L)).thenReturn(List.of(exception("REJECTED", "OPEN", null, LONG_AGO)));
        when(configMapper.selectOne(any())).thenReturn(config("MEDIUM", "L1", 120, 1440, "L2"));
        when(slaEventService.getLatestResponse(any(), any())).thenReturn(null);

        service.scan();

        verify(slaEventService).record(any(), any(), any(),
            eq("L1"), eq("MEDIUM"), any(), any());
    }

    @Test
    @DisplayName("severity 派生: ADDR_ERR → LOW")
    void deriveSeverity_addrErr_isLow() {
        when(exceptionMapper.selectOpenByTenant(1L)).thenReturn(List.of(exception("ADDR_ERR", "OPEN", null, LONG_AGO)));
        when(configMapper.selectOne(any())).thenReturn(config("LOW", "L1", 480, 4320, "L2"));
        when(slaEventService.getLatestResponse(any(), any())).thenReturn(null);

        service.scan();

        verify(slaEventService).record(any(), any(), any(),
            eq("L1"), eq("LOW"), any(), any());
    }

    @Test
    @DisplayName("severity 派生: 未知 type → 跳过, 不写 sla_event 不发 outbox")
    void deriveSeverity_unknownType_skipped() {
        when(exceptionMapper.selectOpenByTenant(1L)).thenReturn(List.of(exception("WEIRD_TYPE", "OPEN", null, LONG_AGO)));

        service.scan();

        verify(slaEventService, never()).record(any(), any(), any(), any(), any(), any(), any());
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("level 判定: handler 含 cs_supervisor → L2")
    void resolveLevel_supervisor_returnsL2() {
        when(exceptionMapper.selectOpenByTenant(1L)).thenReturn(List.of(exception("DAMAGE", "INVESTIGATING", "cs_supervisor_42", LONG_AGO)));
        when(configMapper.selectOne(any())).thenReturn(config("HIGH", "L2", 30, 480, "L3"));
        when(slaEventService.getLatestResponse(any(), any())).thenReturn(null);

        service.scan();

        // 写 SLA event 时 currentLevel=L2
        verify(slaEventService).record(any(), any(), any(),
            eq("L2"), eq("HIGH"), any(), any());
        // 发 outbox 事件: fromLevel=L2, toLevel=L3
        ArgumentCaptor<ExceptionEscalatedEvent> evCap = ArgumentCaptor.forClass(ExceptionEscalatedEvent.class);
        verify(eventBus).publish(evCap.capture());
        ExceptionEscalatedEvent ev = evCap.getValue();
        assertThat(ev.getFromLevel()).isEqualTo("L2");
        assertThat(ev.getToLevel()).isEqualTo("L3");
    }

    @Test
    @DisplayName("level 判定: handler=客服Alice → L1")
    void resolveLevel_normalHandler_returnsL1() {
        when(exceptionMapper.selectOpenByTenant(1L)).thenReturn(List.of(exception("DAMAGE", "INVESTIGATING", "客服Alice", LONG_AGO)));
        when(configMapper.selectOne(any())).thenReturn(config("HIGH", "L1", 30, 240, "L2"));
        when(slaEventService.getLatestResponse(any(), any())).thenReturn(null);

        service.scan();

        verify(slaEventService).record(any(), any(), any(),
            eq("L1"), eq("HIGH"), any(), any());
    }

    @Test
    @DisplayName("scan: 不超期 → 不写 t_sla_event, 不发 outbox")
    void scan_underThreshold_noEscalation() {
        // createdAt = 30 分钟前; resolve_minutes = 240 (4 小时) → 不超期
        when(exceptionMapper.selectOpenByTenant(1L)).thenReturn(List.of(
            exception("DAMAGE", "OPEN", null, LocalDateTime.now().minusMinutes(30))));
        when(configMapper.selectOne(any())).thenReturn(config("HIGH", "L1", 30, 240, "L2"));
        when(slaEventService.getLatestResponse(any(), any())).thenReturn(null);

        service.scan();

        verify(slaEventService, never()).record(any(), any(), any(), any(), any(), any(), any());
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("scan: 超期 → 写 ESCALATED + 发 ExceptionEscalatedEvent")
    void scan_overThreshold_escalates() {
        when(exceptionMapper.selectOpenByTenant(1L)).thenReturn(List.of(exception("DAMAGE", "OPEN", null, LONG_AGO)));
        when(configMapper.selectOne(any())).thenReturn(config("HIGH", "L1", 30, 240, "L2"));
        when(slaEventService.getLatestResponse(any(), any())).thenReturn(null);

        service.scan();

        // 写 sla_event (event_type=ESCALATED)
        verify(slaEventService, atLeastOnce()).record(any(), any(),
            eq("ESCALATED"), any(), any(), any(), any());
        // 发 outbox 事件
        ArgumentCaptor<ExceptionEscalatedEvent> evCap = ArgumentCaptor.forClass(ExceptionEscalatedEvent.class);
        verify(eventBus, atLeastOnce()).publish(evCap.capture());
        ExceptionEscalatedEvent ev = evCap.getValue();
        assertThat(ev.getFromLevel()).isEqualTo("L1");
        assertThat(ev.getToLevel()).isEqualTo("L2");
        assertThat(ev.getSeverity()).isEqualTo("HIGH");
        assertThat(ev.getExceptionId()).isEqualTo(100L);
        assertThat(ev.getNewHandlerUsername()).isEqualTo("system_1_L2");
    }

    @Test
    @DisplayName("scan: L3 (escalate_to_level=NULL) → 不升级")
    void scan_l3NoFurtherEscalation_noOp() {
        // already at L3 (handler 含 cs_manager), escalate_to_level null → 不升级
        when(exceptionMapper.selectOpenByTenant(1L)).thenReturn(List.of(
            exception("DAMAGE", "INVESTIGATING", "cs_manager_1", LONG_AGO)));
        when(configMapper.selectOne(any())).thenReturn(config("HIGH", "L3", 30, 1440, null));

        service.scan();

        verify(slaEventService, never()).record(any(), any(), any(), any(), any(), any(), any());
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("scan: 没配 config (tenant 没种 SLA) → 不升级")
    void scan_noConfig_noEscalation() {
        when(exceptionMapper.selectOpenByTenant(1L)).thenReturn(List.of(exception("DAMAGE", "OPEN", null, LONG_AGO)));
        when(configMapper.selectOne(any())).thenReturn(null);

        service.scan();

        verify(slaEventService, never()).record(any(), any(), any(), any(), any(), any(), any());
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("resolveStart: 已有 L1_RESPONDED → 用 responded.occurredAt 作为起点")
    void resolveStart_usesL1RespondedTime() {
        // 7 天前创建, 3 天前响应 (handled)
        LocalDateTime respondedAt = LocalDateTime.now().minusDays(3);
        when(exceptionMapper.selectOpenByTenant(1L)).thenReturn(List.of(
            exception("DAMAGE", "INVESTIGATING", "客服Bob", LONG_AGO)));
        // resolve=480 min = 8h; 3 天 >> 8h → 升级
        when(configMapper.selectOne(any())).thenReturn(config("HIGH", "L1", 30, 480, "L2"));
        when(slaEventService.getLatestResponse(any(), any())).thenReturn(
            new SlaEventDto(null, 1L, 100L, "L1_RESPONDED", "L1", "HIGH", respondedAt, null));

        service.scan();

        verify(slaEventService, atLeastOnce()).record(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("scan: slaEventService.record 返回 empty (UNIQUE KEY 命中) → 跳过 outbox publish")
    void scan_duplicateSlaEvent_skipsOutboxPublish() {
        when(exceptionMapper.selectOpenByTenant(1L)).thenReturn(List.of(exception("DAMAGE", "OPEN", null, LONG_AGO)));
        when(configMapper.selectOne(any())).thenReturn(config("HIGH", "L1", 30, 240, "L2"));
        when(slaEventService.getLatestResponse(any(), any())).thenReturn(null);
        // 模拟 UNIQUE KEY 命中 — record() 返回 empty
        when(slaEventService.record(any(), any(), any(), any(), any(), any(), any()))
            .thenReturn(Optional.empty());

        service.scan();

        // SLA event row 仍尝试写入 (insert 抛 DuplicateKey 在 SlaEventServiceImpl 内部被吞)
        verify(slaEventService).record(any(), any(), any(), any(), any(), any(), any());
        // 但 outbox 不能发布 — 否则会在 lumen-dispatch 产生重复 handler 更新
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("payload 序列化失败 → 不写 sla_event、不发 outbox, 且异常被记进日志 (不静默吞)")
    void scan_payloadSerializationFails_writesNothingAndLogsError() throws JsonProcessingException {
        ObjectMapper failing = mock(ObjectMapper.class);
        when(failing.writeValueAsString(any())).thenThrow(new JsonProcessingException("boom") {});
        EscalationServiceImpl serviceWithBrokenMapper = new EscalationServiceImpl(
            configMapper, exceptionMapper, calculator,
            calendarService, holidayService, slaEventService,
            eventBus, failing, txManager, levelResolver, provisioner, "1");

        when(exceptionMapper.selectOpenByTenant(1L))
            .thenReturn(List.of(exception("DAMAGE", "OPEN", null, LONG_AGO)));
        when(configMapper.selectOne(any())).thenReturn(config("HIGH", "L1", 30, 240, "L2"));
        when(slaEventService.getLatestResponse(any(), any())).thenReturn(null);

        Logger logger = (Logger) LoggerFactory.getLogger(EscalationServiceImpl.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            serviceWithBrokenMapper.scan();
        } finally {
            logger.detachAppender(appender);
        }

        // 1) 没有写 sla_event、没有发 outbox（异常在写事件之前就抛了）
        verify(slaEventService, never()).record(any(), any(), any(), any(), any(), any(), any());
        verify(eventBus, never()).publish(any());

        // 2) 异常**不是**被静默吞掉 —— 它被带异常对象记进了日志。
        //    ⚠ 断言的是 **scanTenant 的内层 catch**（"Escalation check failed: ..."），
        //      不是 scan() 的外层 catch（"SLA scan failed for tenant ..."）——
        //      因为异常是在「每条工单一个事务」的内层抛出来的。
        assertThat(appender.list)
            .as("异常必须被记进日志 (带异常对象) —— 否则就是静默吞异常")
            .isNotEmpty();
        assertThat(appender.list)
            .anyMatch(e -> e.getFormattedMessage().contains("Escalation check failed")
                && e.getThrowableProxy() != null);
    }

    @Test
    @DisplayName("scan: 本来没有 TenantContext ⇒ 扫完仍然是空的 (调度线程复用, 不能留脏)")
    void scan_leavesTenantContextEmptyWhenCallerHadNone() {
        when(exceptionMapper.selectOpenByTenant(1L)).thenReturn(List.of());
        TenantContext.clear();

        service.scan();

        assertThat(TenantContext.get()).isNull();
    }

    @Test
    @DisplayName("scan: 扫完把调用方原有的 TenantContext 原样还回去 (借了要还)")
    void scan_restoresCallerTenantContextAfterScan() {
        when(exceptionMapper.selectOpenByTenant(1L)).thenReturn(List.of());
        TenantContext.set(999L);

        service.scan();

        assertThat(TenantContext.get()).isEqualTo(999L);
    }

    @Test
    @DisplayName("scan: provisioner 抛异常 → 调用方的 TenantContext 仍被还原")
    void scan_provisionerThrows_restoresCallerTenantContext() {
        TenantContext.set(999L);
        doThrow(new IllegalStateException("provision failed"))
            .when(provisioner).ensureDefaults(1L);

        service.scan();   // scan() 内部 catch + log, 异常不外抛

        // ⚠ 必须显式断言「异常路径真的走到了」—— 否则这条用例与「正常路径也能通过」的
        //   scan_restoresCallerTenantContextAfterScan 没有区别, doThrow 静默失配也照样绿。
        verify(provisioner).ensureDefaults(1L);
        // 扫描确实夭折在 provisioner 这一步 ⇒ 根本没走到查工单那一步
        verify(exceptionMapper, never()).selectOpenByTenant(anyLong());

        assertThat(TenantContext.get()).isEqualTo(999L);
    }

    @Test
    @DisplayName("scan: 扫描期间把 TenantContext 设成被扫租户 (MP 拦截器靠它注入 tenant_id)")
    void scan_setsTenantContextDuringScan() {
        AtomicReference<Long> seen = new AtomicReference<>();
        // ⚠ 只 stub 一次: 同一个方法 stub 两遍 (1L 与 anyLong()) 会让前一个变成
        //   UnnecessaryStubbing —— 本测试类用 MockitoExtension 默认的 STRICT_STUBS。
        when(exceptionMapper.selectOpenByTenant(anyLong())).thenAnswer(inv -> {
            seen.set(TenantContext.get());
            return List.of();
        });

        service.scan();

        assertThat(seen.get()).isEqualTo(1L);
    }

    @Test
    @DisplayName("4.12: 普通客服接手 + 历史已达 L3 → 不写 SLA 事件、不发 outbox")
    void scan_plainHandler_afterHistoryL3_doesNotEscalate() {
        when(exceptionMapper.selectOpenByTenant(1L)).thenReturn(List.of(
            exception("DAMAGE", "INVESTIGATING", "客服Alice", LONG_AGO)));
        when(slaEventService.getHighestLevel(1L, 100L)).thenReturn("L3");

        service.scan();

        verify(slaEventService, never()).record(any(), any(), any(), any(), any(), any(), any());
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("4.12: 普通客服接手 + 历史已达 L2 → 仍按 L2 升到 L3")
    void scan_plainHandler_afterHistoryL2_escalatesToL3() {
        when(exceptionMapper.selectOpenByTenant(1L)).thenReturn(List.of(
            exception("DAMAGE", "INVESTIGATING", "客服Alice", LONG_AGO)));
        when(slaEventService.getHighestLevel(1L, 100L)).thenReturn("L2");
        when(configMapper.selectOne(any())).thenReturn(config("HIGH", "L2", 30, 480, "L3"));
        when(slaEventService.getLatestResponse(any(), any())).thenReturn(null);

        service.scan();

        verify(slaEventService).record(any(), any(), any(),
            eq("L2"), eq("HIGH"), any(), any());
        ArgumentCaptor<ExceptionEscalatedEvent> cap = ArgumentCaptor.forClass(ExceptionEscalatedEvent.class);
        verify(eventBus).publish(cap.capture());
        assertThat(cap.getValue().getFromLevel()).isEqualTo("L2");
        assertThat(cap.getValue().getToLevel()).isEqualTo("L3");
    }

    // ================================================================
    // helpers
    // ================================================================

    private static WmsDeliveryExceptionView exception(String type, String status, String handler, LocalDateTime createdAt) {
        WmsDeliveryExceptionView ex = new WmsDeliveryExceptionView();
        ex.setId(100L);
        ex.setTenantId(1L);
        ex.setOrderId(99L);
        ex.setType(type);
        ex.setStatus(status);
        ex.setHandler(handler);
        ex.setDescription("test");
        ex.setCreatedAt(createdAt);
        return ex;
    }

    private static SlaConfig config(String severity, String level, int responseMin, int resolveMin, String escalateTo) {
        SlaConfig c = new SlaConfig();
        c.setId(1L);
        c.setTenantId(1L);
        c.setSeverity(severity);
        c.setLevel(level);
        c.setResponseMinutes(responseMin);
        c.setResolveMinutes(resolveMin);
        c.setEscalateToLevel(escalateTo);
        return c;
    }
}
