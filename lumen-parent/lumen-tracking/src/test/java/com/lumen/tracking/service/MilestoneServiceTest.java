package com.lumen.tracking.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.EventBus;
import com.lumen.tracking.entity.MilestoneInstance;
import com.lumen.tracking.entity.TrackingEvent;
import com.lumen.tracking.mapper.MilestoneInstanceMapper;
import com.lumen.tracking.mapper.TrackingEventMapper;
import com.lumen.tracking.service.impl.MilestoneServiceImpl;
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
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MilestoneServiceTest {

    @Mock private MilestoneInstanceMapper milestoneMapper;
    @Mock private TrackingEventMapper trackingMapper;
    @Mock private EventBus eventBus;

    private MilestoneService service;

    @BeforeEach
    void setUp() {
        for (Class<?> entity : new Class<?>[]{MilestoneInstance.class, TrackingEvent.class}) {
            MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
            assistant.setCurrentNamespace(entity.getName());
            TableInfoHelper.initTableInfo(assistant, entity);
        }
        doAnswer(inv -> {
            MilestoneInstance row = inv.getArgument(0);
            row.setId(500L);
            return 1;
        }).when(milestoneMapper).insert(any(MilestoneInstance.class));
        service = new MilestoneServiceImpl(milestoneMapper, trackingMapper, eventBus);
    }

    @Test
    @DisplayName("六个标准事件均映射到 M-04..M-09")
    void allMappings() {
        Map<String, String> expected = Map.of(
                "SHIPPED", "M-04",
                "IN_TRANSIT", "M-05",
                "ARRIVAL_PORT", "M-06",
                "CUSTOMS_RELEASED", "M-07",
                "OUT_FOR_DELIVERY", "M-08",
                "DELIVERED", "M-09");
        expected.keySet().forEach(eventType -> {
            when(milestoneMapper.selectOne(any())).thenReturn(null);
            service.onPublished(1L, event(eventType));
        });
        ArgumentCaptor<DomainEvent> captor = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus, times(6)).publish(captor.capture());
        assertThat(captor.getAllValues()).extracting(DomainEvent::eventType)
                .containsOnly("tracking.milestone_reached");
        assertThat(captor.getAllValues())
                .extracting(e -> ((com.lumen.tracking.event.TrackingEvent) e).getMileCode())
                .containsExactlyInAnyOrderElementsOf(expected.values());
        verify(milestoneMapper, times(6)).insert(any(MilestoneInstance.class));
    }

    @Test
    @DisplayName("首次命中：落里程碑实例并回填事件")
    void firstHitCreatesInstance() {
        when(milestoneMapper.selectOne(any())).thenReturn(null);

        service.onPublished(1L, event("SHIPPED"));

        verify(milestoneMapper, times(1)).insert(any(MilestoneInstance.class));
        verify(trackingMapper, times(1)).update(any(), any());
        verify(eventBus, times(1)).publish(any());
    }

    @Test
    @DisplayName("重复命中：不再创建实例、不再发事件")
    void duplicateHitIsIdempotent() {
        MilestoneInstance existing = new MilestoneInstance();
        existing.setId(500L);
        existing.setMileCode("M-04");
        when(milestoneMapper.selectOne(any())).thenReturn(existing);

        service.onPublished(1L, event("SHIPPED"));

        verify(milestoneMapper, never()).insert(any(MilestoneInstance.class));
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("未映射事件：无副作用")
    void unmappedEventDoesNothing() {
        service.onPublished(1L, event("WEATHER_UPDATE"));

        verify(milestoneMapper, never()).insert(any(MilestoneInstance.class));
        verify(trackingMapper, never()).update(any(), any());
        verify(eventBus, never()).publish(any());
    }

    private static TrackingEvent event(String standard) {
        TrackingEvent row = new TrackingEvent();
        row.setId(100L);
        row.setTenantId(1L);
        row.setOrderId(7L);
        row.setEventType(standard);
        row.setEventTime(LocalDateTime.of(2026, 12, 10, 10, 0));
        return row;
    }
}
