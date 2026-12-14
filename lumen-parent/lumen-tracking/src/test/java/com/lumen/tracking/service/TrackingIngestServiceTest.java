package com.lumen.tracking.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.tracking.TrackingException;
import com.lumen.tracking.dto.TrackingDtos;
import com.lumen.tracking.entity.TrackingEvent;
import com.lumen.tracking.mapper.TrackingEventMapper;
import com.lumen.tracking.service.impl.TrackingIngestServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import org.apache.ibatis.builder.MapperBuilderAssistant;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TrackingIngestServiceTest {

    @Mock private TrackingEventMapper mapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private NormalizationHook hook;
    @Mock private StateMachineEngine stateMachineEngine;
    @Mock private EventBus eventBus;
    @Mock private MilestoneService milestoneService;
    @Mock private ExceptionService exceptionService;

    private TrackingIngestService service;

    @BeforeEach
    void setUp() {
        MapperBuilderAssistant assistant =
                new MapperBuilderAssistant(new MybatisConfiguration(), "");
        assistant.setCurrentNamespace(TrackingEvent.class.getName());
        TableInfoHelper.initTableInfo(assistant, TrackingEvent.class);

        service = new TrackingIngestServiceImpl(mapper, numberGenerator, hook,
                stateMachineEngine, eventBus, milestoneService, exceptionService);
        when(numberGenerator.generate("TRK")).thenReturn("TRK-20261210-000001");
        doAnswer(inv -> {
            TrackingEvent e = inv.getArgument(0);
            e.setId(100L);
            return 1;
        }).when(mapper).insert(any(TrackingEvent.class));
        when(mapper.update(any(), any())).thenReturn(1);
    }

    @Test
    @DisplayName("正常入站：RAW→NORMALIZED→PUBLISHED 并发布 2 个事件")
    void ingestPublishesNormalizedAndPublished() {
        when(hook.normalize("SHIPPED")).thenReturn("SHIPPED");
        when(mapper.selectList(any())).thenReturn(List.of());

        TrackingDtos.EventView view = service.ingest(1L, request("req-1", "SHIPPED"));

        assertThat(view.pipelineStatus()).isEqualTo("PUBLISHED");
        assertThat(view.eventType()).isEqualTo("SHIPPED");
        assertThat(view.eventNo()).isEqualTo("TRK-20261210-000001");
        verify(milestoneService, times(1)).onPublished(any(), any());

        ArgumentCaptor<DomainEvent> captor = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus, times(2)).publish(captor.capture());
        assertThat(captor.getAllValues()).extracting(DomainEvent::eventType)
                .containsExactly("tracking.normalized", "tracking.published");
    }

    @Test
    @DisplayName("同 request_id 重复入站：直接返回旧行，不重发事件")
    void duplicateRequestIdIsIdempotent() {
        when(mapper.selectOne(any())).thenReturn(row("PUBLISHED", "SHIPPED"));

        TrackingDtos.EventView view = service.ingest(1L, request("req-1", "SHIPPED"));

        assertThat(view.id()).isEqualTo(100L);
        verify(mapper, never()).insert(any(TrackingEvent.class));
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("同业务 30 分钟内重复事件：走 DISCARDED")
    void duplicateWithinToleranceIsDiscarded() {
        when(hook.normalize("SHIPPED")).thenReturn("SHIPPED");
        when(mapper.selectList(any())).thenReturn(List.of(row("PUBLISHED", "SHIPPED")));

        TrackingDtos.EventView view = service.ingest(1L, request("req-2", "SHIPPED"));

        assertThat(view.pipelineStatus()).isEqualTo("DISCARDED");
        verify(milestoneService, never()).onPublished(any(), any());
        ArgumentCaptor<DomainEvent> captor = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus, times(2)).publish(captor.capture());
        assertThat(captor.getAllValues()).extracting(DomainEvent::eventType)
                .contains("tracking.discarded");
    }

    @Test
    @DisplayName("无法识别的原始类型：走 DISCARDED")
    void unrecognizedTypeIsDiscarded() {
        when(hook.normalize("UNKNOWN")).thenReturn(null);
        when(mapper.selectList(any())).thenReturn(List.of());

        TrackingDtos.EventView view = service.ingest(1L, request("req-3", "UNKNOWN"));

        assertThat(view.pipelineStatus()).isEqualTo("DISCARDED");
        verify(eventBus, times(2)).publish(any());
    }

    @Test
    @DisplayName("参数不完整：PARAM_INVALID")
    void invalidRequestRejected() {
        assertThatThrownBy(() -> service.ingest(1L, request(null, "SHIPPED")))
                .isInstanceOf(TrackingException.class);
        verify(mapper, never()).insert(any(TrackingEvent.class));
    }

    @Test
    @DisplayName("查询单条事件")
    void getEvent() {
        when(mapper.selectOne(any())).thenReturn(row("PUBLISHED", "SHIPPED"));

        TrackingDtos.EventView view = service.get(1L, 100L);

        assertThat(view.id()).isEqualTo(100L);
        assertThat(view.pipelineStatus()).isEqualTo("PUBLISHED");
    }

    @Test
    @DisplayName("list：按委托单 + 管道状态过滤，id 倒序")
    void listFiltersByOrderAndPipelineStatus() {
        TrackingEvent a = row("PUBLISHED", "SHIPPED");
        a.setId(101L);
        TrackingEvent b = row("DISCARDED", null);
        b.setId(102L);
        b.setDiscardedReason("DUPLICATE_WITHIN_TOLERANCE");
        when(mapper.selectList(any())).thenReturn(List.of(b, a));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<TrackingEvent>> cap =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        List<TrackingDtos.EventView> views = service.list(1L, 7L, "PUBLISHED");
        verify(mapper).selectList(cap.capture());

        var wrapper = cap.getValue();
        // eq 的实参惰性写入 paramNameValuePairs，必须先渲染一次 SQL 片段。
        String sql = wrapper.getSqlSegment();
        assertThat(wrapper.getParamNameValuePairs().values()).contains(1L, 7L, "PUBLISHED");
        assertThat(sql.toUpperCase()).contains("ORDER BY", "DESC");

        assertThat(views).hasSize(2);
        assertThat(views.get(0).id()).isEqualTo(102L);
        assertThat(views.get(0).discardedReason()).isEqualTo("DUPLICATE_WITHIN_TOLERANCE");
        assertThat(views.get(1).pipelineStatus()).isEqualTo("PUBLISHED");
    }

    @Test
    @DisplayName("list：空白过滤参数不进 where")
    void listIgnoresBlankFilters() {
        when(mapper.selectList(any())).thenReturn(List.of());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<TrackingEvent>> cap =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        service.list(1L, null, "   ");
        verify(mapper).selectList(cap.capture());

        var wrapper = cap.getValue();
        wrapper.getSqlSegment();
        assertThat(wrapper.getParamNameValuePairs().values()).containsExactly(1L);
    }

    private static TrackingDtos.IngestRequest request(String requestId, String rawType) {
        return new TrackingDtos.IngestRequest(requestId, "EDI", "SRC-1", 7L, 8L,
                "MSKU1234567", rawType, LocalDateTime.of(2026, 12, 10, 10, 0),
                "test event", "{}");
    }

    private static TrackingEvent row(String status, String eventType) {
        TrackingEvent row = new TrackingEvent();
        row.setId(100L);
        row.setTenantId(1L);
        row.setEventNo("TRK-20261210-000001");
        row.setRequestId("req-1");
        row.setOrderId(7L);
        row.setBusinessKey("7|SHIPPED");
        row.setRawType("SHIPPED");
        row.setEventType(eventType);
        row.setEventTime(LocalDateTime.of(2026, 12, 10, 10, 0));
        row.setPipelineStatus(status);
        return row;
    }
}
