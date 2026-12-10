package com.lumen.tracking.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.tracking.dto.TrackingDtos;
import com.lumen.tracking.entity.Eta;
import com.lumen.tracking.mapper.EtaMapper;
import com.lumen.tracking.service.impl.EtaServiceImpl;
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

import java.math.BigDecimal;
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
class EtaServiceTest {

    @Mock private EtaMapper mapper;
    @Mock private StateMachineEngine stateMachineEngine;
    @Mock private EventBus eventBus;

    private EtaService service;

    @BeforeEach
    void setUp() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        assistant.setCurrentNamespace(Eta.class.getName());
        TableInfoHelper.initTableInfo(assistant, Eta.class);
        doAnswer(inv -> {
            Eta row = inv.getArgument(0);
            row.setId(300L);
            return 1;
        }).when(mapper).insert(any(Eta.class));
        when(mapper.update(any(), any())).thenReturn(1);
        service = new EtaServiceImpl(mapper, stateMachineEngine, eventBus);
    }

    @Test
    @DisplayName("generate：落 GENERATED 并发布 eta.generated")
    void generate() {
        TrackingDtos.EtaView view = service.generate(1L, request(BASE.plusHours(10)));

        assertThat(view.status()).isEqualTo("GENERATED");
        verify(eventBus, times(1)).publish(any());
        assertThat(lastEventType()).isEqualTo("eta.generated");
    }

    @Test
    @DisplayName("重复 generate：幂等返回旧行，不重发事件")
    void duplicateGenerateIsIdempotent() {
        when(mapper.selectOne(any())).thenReturn(row("GENERATED", BASE.plusHours(10)));

        TrackingDtos.EtaView view = service.generate(1L, request(BASE.plusHours(10)));

        assertThat(view.id()).isEqualTo(300L);
        verify(mapper, never()).insert(any(Eta.class));
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("refresh 变化 2h 以内：静默不写库")
    void refreshWithinThresholdIsSilent() {
        when(mapper.selectOne(any())).thenReturn(row("GENERATED", BASE));

        TrackingDtos.EtaView view = service.refresh(1L, request(BASE.plusMinutes(90)));

        assertThat(view.predictedAt()).isEqualTo(BASE);
        verify(mapper, never()).update(any(), any());
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("refresh 变化超过 2h：写 REFRESHED 并发布 eta.updated")
    void refreshBeyondThreshold() {
        when(mapper.selectOne(any())).thenReturn(row("GENERATED", BASE));

        TrackingDtos.EtaView view = service.refresh(1L, request(BASE.plusHours(3)));

        assertThat(view.status()).isEqualTo("REFRESHED");
        assertThat(view.predictedAt()).isEqualTo(BASE.plusHours(3));
        assertThat(lastEventType()).isEqualTo("eta.updated");
    }

    @Test
    @DisplayName("confirm：发布 eta.confirmed")
    void confirm() {
        when(mapper.selectOne(any())).thenReturn(row("REFRESHED", BASE));

        TrackingDtos.EtaView view = service.confirm(1L, 300L);

        assertThat(view.status()).isEqualTo("CONFIRMED");
        assertThat(view.confirmedAt()).isNotNull();
        assertThat(lastEventType()).isEqualTo("eta.confirmed");
    }

    @Test
    @DisplayName("scanStale：超时未确认行 CAS 标 STALE 并发布 eta.stale")
    void scanStale() {
        Eta stale = row("GENERATED", LocalDateTime.now().minusHours(40));
        when(mapper.selectList(any())).thenReturn(List.of(stale));

        int count = service.scanStale();

        assertThat(count).isEqualTo(1);
        assertThat(stale.getStatus()).isEqualTo("STALE");
        assertThat(lastEventType()).isEqualTo("eta.stale");
    }

    private String lastEventType() {
        ArgumentCaptor<DomainEvent> captor = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus, times(1)).publish(captor.capture());
        return captor.getValue().eventType();
    }

    private static final LocalDateTime BASE = LocalDateTime.of(2026, 12, 10, 10, 0);

    private static TrackingDtos.EtaRequest request(LocalDateTime predictedAt) {
        return new TrackingDtos.EtaRequest("BOOKING", 8L, "ARRIVAL",
                predictedAt, new BigDecimal("0.8"), "v1");
    }

    private static Eta row(String status, LocalDateTime predictedAt) {
        Eta row = new Eta();
        row.setId(300L);
        row.setTenantId(1L);
        row.setRelatedBizType("BOOKING");
        row.setRelatedBizId(8L);
        row.setTargetEvent("ARRIVAL");
        row.setPredictedAt(predictedAt);
        row.setConfidence(new BigDecimal("0.8"));
        row.setStatus(status);
        return row;
    }
}
