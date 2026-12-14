package com.lumen.tracking.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.tracking.dto.TrackingDtos;
import com.lumen.tracking.entity.ExceptionEvent;
import com.lumen.tracking.entity.TrackingEvent;
import com.lumen.tracking.mapper.ExceptionEventMapper;
import com.lumen.tracking.mapper.TrackingEventMapper;
import com.lumen.tracking.service.impl.ExceptionServiceImpl;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ExceptionServiceTest {

    @Mock private ExceptionEventMapper mapper;
    @Mock private TrackingEventMapper trackingMapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private StateMachineEngine stateMachineEngine;
    @Mock private EventBus eventBus;

    private ExceptionService service;

    @BeforeEach
    void setUp() {
        for (Class<?> entity : new Class<?>[]{ExceptionEvent.class, TrackingEvent.class}) {
            MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
            assistant.setCurrentNamespace(entity.getName());
            TableInfoHelper.initTableInfo(assistant, entity);
        }
        when(numberGenerator.generate("EXC")).thenReturn("EXC-20261210-000001");
        doAnswer(inv -> {
            ExceptionEvent row = inv.getArgument(0);
            row.setId(400L);
            return 1;
        }).when(mapper).insert(any(ExceptionEvent.class));
        when(mapper.update(any(), any())).thenReturn(1);
        service = new ExceptionServiceImpl(mapper, trackingMapper, numberGenerator,
                stateMachineEngine, eventBus);
    }

    @Test
    @DisplayName("create：HIGH 等级按 15 分钟/4 小时设置 SLA")
    void createSetsSla() {
        LocalDateTime base = LocalDateTime.of(2026, 12, 10, 10, 0);
        TrackingDtos.ExceptionView view = service.create(1L, new TrackingDtos.ExceptionCreateRequest(
                7L, 100L, "DAMAGE", "HIGH", "货损", base, "承运人"));

        assertThat(view.status()).isEqualTo("PENDING");
        assertThat(view.slaFirstResponseAt()).isEqualTo(base.plusMinutes(15));
        assertThat(view.slaResolveAt()).isEqualTo(base.plusHours(4));
        assertThat(lastEventType()).isEqualTo("tracking.exception_created");
    }

    @Test
    @DisplayName("createFromEvent：DELAY 映射 MEDIUM 并回填异常 id")
    void createFromEvent() {
        TrackingEvent event = trackingEvent("PUBLISHED");
        TrackingDtos.ExceptionView view = service.createFromEvent(1L, event, "DELAY");

        assertThat(view.severity()).isEqualTo("MEDIUM");
        verify(trackingMapper, times(1)).update(any(), any());
        assertThat(lastEventType()).isEqualTo("tracking.exception_created");
    }

    @Test
    @DisplayName("createFromEvent：非异常事件无副作用")
    void nonExceptionEventIgnored() {
        assertThat(service.createFromEvent(1L, trackingEvent("PUBLISHED"), "SHIPPED")).isNull();
        verify(mapper, never()).insert(any(ExceptionEvent.class));
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("assign：PENDING→PROCESSING 并启动首响时钟")
    void assign() {
        when(mapper.selectOne(any())).thenReturn(exception("PENDING", 0));

        TrackingDtos.ExceptionView view = service.assign(1L, 400L, 9L);

        assertThat(view.status()).isEqualTo("PROCESSING");
        assertThat(lastEventType()).isEqualTo("tracking.exception_assigned");
    }

    @Test
    @DisplayName("escalate：等级 +1")
    void escalate() {
        when(mapper.selectOne(any())).thenReturn(exception("PROCESSING", 0));

        TrackingDtos.ExceptionView view = service.escalate(1L, 400L, "SLA_TIMEOUT");

        assertThat(view.status()).isEqualTo("ESCALATED");
        assertThat(view.escalatedLevel()).isEqualTo(1);
        assertThat(lastEventType()).isEqualTo("tracking.exception_escalated");
    }

    @Test
    @DisplayName("ticket：PROCESSING→TICKETED")
    void ticket() {
        when(mapper.selectOne(any())).thenReturn(exception("ESCALATED", 1));

        TrackingDtos.ExceptionView view = service.ticket(1L, 400L, "TKT-1");

        assertThat(view.status()).isEqualTo("TICKETED");
        assertThat(lastEventType()).isEqualTo("tracking.exception_ticketed");
    }

    @Test
    @DisplayName("resolve / close / reopen 全链路")
    void resolveCloseReopen() {
        when(mapper.selectOne(any())).thenReturn(exception("PROCESSING", 0));
        assertThat(service.resolve(1L, 400L, "已改派").status()).isEqualTo("RESOLVED");

        when(mapper.selectOne(any())).thenReturn(exception("RESOLVED", 0));
        assertThat(service.close(1L, 400L).status()).isEqualTo("CLOSED");

        when(mapper.selectOne(any())).thenReturn(exception("CLOSED", 0));
        TrackingDtos.ExceptionView reopened = service.reopen(1L, 400L, "客户异议");
        assertThat(reopened.status()).isEqualTo("REOPENED");
        assertThat(reopened.escalatedLevel()).isZero();

        ArgumentCaptor<DomainEvent> captor = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus, times(3)).publish(captor.capture());
        assertThat(captor.getAllValues()).extracting(DomainEvent::eventType)
                .containsExactly("tracking.exception_resolved", "tracking.exception_closed",
                        "tracking.exception_reopened");
    }

    private String lastEventType() {
        ArgumentCaptor<DomainEvent> captor = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus, times(1)).publish(captor.capture());
        return captor.getValue().eventType();
    }

    @Test
    @DisplayName("list：按状态 + 等级过滤，id 倒序")
    void listFiltersByStatusAndSeverity() {
        ExceptionEvent high = exception("ESCALATED", 2);
        high.setSeverity("HIGH");
        ExceptionEvent low = exception("PENDING", 0);
        when(mapper.selectList(any())).thenReturn(List.of(high, low));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<ExceptionEvent>> cap =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        List<TrackingDtos.ExceptionView> views = service.list(1L, "ESCALATED", "HIGH");
        verify(mapper).selectList(cap.capture());

        var wrapper = cap.getValue();
        String sql = wrapper.getSqlSegment();
        assertThat(wrapper.getParamNameValuePairs().values()).contains(1L, "ESCALATED", "HIGH");
        assertThat(sql.toUpperCase()).contains("ORDER BY", "DESC");
        assertThat(views).hasSize(2);
        assertThat(views.get(0).escalatedLevel()).isEqualTo(2);
    }

    @Test
    @DisplayName("list：空白过滤参数不进 where")
    void listIgnoresBlankFilters() {
        when(mapper.selectList(any())).thenReturn(List.of());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<ExceptionEvent>> cap =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        service.list(1L, "  ", null);
        verify(mapper).selectList(cap.capture());

        var wrapper = cap.getValue();
        wrapper.getSqlSegment();
        assertThat(wrapper.getParamNameValuePairs().values()).containsExactly(1L);
    }

    @Test
    @DisplayName("get：详情视图带描述/负责方/根因/方案/指派人")
    void getExposesHandlingFields() {
        ExceptionEvent row = exception("PROCESSING", 0);
        row.setDescription("上海港压港两天");
        row.setResponsibleParty("CARRIER");
        row.setRootCause("船期调整");
        row.setSolution("改配加班船");
        row.setAssignee(88L);
        when(mapper.selectOne(any())).thenReturn(row);

        TrackingDtos.ExceptionView view = service.get(1L, 400L);

        assertThat(view.description()).isEqualTo("上海港压港两天");
        assertThat(view.responsibleParty()).isEqualTo("CARRIER");
        assertThat(view.rootCause()).isEqualTo("船期调整");
        assertThat(view.solution()).isEqualTo("改配加班船");
        assertThat(view.assignee()).isEqualTo(88L);
    }

    private static TrackingEvent trackingEvent(String status) {
        TrackingEvent row = new TrackingEvent();
        row.setId(100L);
        row.setTenantId(1L);
        row.setOrderId(7L);
        row.setDescription("延误");
        row.setEventTime(LocalDateTime.of(2026, 12, 10, 10, 0));
        row.setPipelineStatus(status);
        return row;
    }

    private static ExceptionEvent exception(String status, int level) {
        ExceptionEvent row = new ExceptionEvent();
        row.setId(400L);
        row.setTenantId(1L);
        row.setOrderId(7L);
        row.setExceptionNo("EXC-20261210-000001");
        row.setExceptionType("DELAY");
        row.setSeverity("MEDIUM");
        row.setStatus(status);
        row.setEscalatedLevel(level);
        return row;
    }
}
