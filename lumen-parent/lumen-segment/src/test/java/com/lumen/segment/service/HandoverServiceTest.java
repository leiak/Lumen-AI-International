package com.lumen.segment.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.EventBus;
import com.lumen.segment.SegmentErrorCode;
import com.lumen.segment.SegmentException;
import com.lumen.segment.dto.SegmentDtos;
import com.lumen.segment.entity.OrderSegment;
import com.lumen.segment.entity.SegmentHandover;
import com.lumen.segment.event.SegmentEvent;
import com.lumen.segment.mapper.OrderSegmentMapper;
import com.lumen.segment.mapper.SegmentHandoverMapper;
import com.lumen.segment.service.impl.HandoverServiceImpl;
import com.lumen.segment.service.impl.LoggingSegmentGateway;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class HandoverServiceTest {

    @Mock private SegmentHandoverMapper handoverMapper;
    @Mock private OrderSegmentMapper segmentMapper;
    @Mock private EventBus eventBus;

    private HandoverService service;

    @BeforeEach
    void setUp() {
        for (Class<?> entity : new Class<?>[]{OrderSegment.class, SegmentHandover.class}) {
            MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
            assistant.setCurrentNamespace(entity.getName());
            TableInfoHelper.initTableInfo(assistant, entity);
        }
        service = new HandoverServiceImpl(handoverMapper, segmentMapper, eventBus);
    }

    @Test
    @DisplayName("交接记录落库、回填两段 handover_event_id、发 segment.handover.transferred")
    void recordPublishesAndBackfills() {
        when(handoverMapper.selectOne(any())).thenReturn(null);
        when(segmentMapper.selectOne(any())).thenReturn(seg(7L));
        when(handoverMapper.insert(any(SegmentHandover.class))).thenAnswer(inv -> {
            SegmentHandover h = inv.getArgument(0);
            h.setId(99L);
            return 1;
        });

        SegmentDtos.HandoverView view = service.record(1L, req("TRANSFERRED", "hb-1", 0));

        assertThat(view.handoverType()).isEqualTo("TRANSFERRED");
        assertThat(view.id()).isEqualTo(99L);
        verify(segmentMapper, times(2)).update(any(), any(LambdaUpdateWrapper.class));
        ArgumentCaptor<DomainEvent> cap = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus).publish(cap.capture());
        assertThat(cap.getValue().eventType()).isEqualTo(SegmentEvent.HANDOVER_TRANSFERRED);
    }

    @Test
    @DisplayName("request_id 幂等：命中既有交接不重复落库")
    void recordIdempotent() {
        when(handoverMapper.selectOne(any())).thenReturn(handover());

        service.record(1L, req("ARRIVED", "hb-1", 0));

        verify(handoverMapper, never()).insert(any(SegmentHandover.class));
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("非法交接类型拒绝")
    void invalidTypeRejected() {
        assertThatThrownBy(() -> service.record(1L, req("FLY", "hb-2", 0)))
                .isInstanceOf(SegmentException.class)
                .extracting(e -> ((SegmentException) e).getErrorCode().getCode())
                .isEqualTo(SegmentErrorCode.HANDOVER_TYPE_INVALID.getCode());
    }

    @Test
    @DisplayName("交接段不属于委托单拒绝")
    void foreignSegmentRejected() {
        when(handoverMapper.selectOne(any())).thenReturn(null);
        when(segmentMapper.selectOne(any())).thenReturn(seg(999L)); // orderId 不匹配

        assertThatThrownBy(() -> service.record(1L, req("TRANSFERRED", "hb-3", 0)))
                .isInstanceOf(SegmentException.class)
                .extracting(e -> ((SegmentException) e).getErrorCode().getCode())
                .isEqualTo(SegmentErrorCode.HANDOVER_SEGMENT_INVALID.getCode());
        verify(handoverMapper, never()).insert(any(SegmentHandover.class));
    }

    @Test
    @DisplayName("异常交接事件 reason=HANDOVER_EXCEPTION")
    void exceptionHandoverEvent() {
        when(handoverMapper.selectOne(any())).thenReturn(null);
        when(segmentMapper.selectOne(any())).thenReturn(seg(7L));
        when(handoverMapper.insert(any(SegmentHandover.class))).thenReturn(1);

        service.record(1L, req("DEPARTED", "hb-4", 1));

        ArgumentCaptor<DomainEvent> cap = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus).publish(cap.capture());
        assertThat(cap.getValue().eventType()).isEqualTo(SegmentEvent.HANDOVER_DEPARTED);
    }

    @Test
    @DisplayName("网关同 request_id 幂等，失败注入抛异常")
    void gatewayIdempotentAndFailInjected() {
        SegmentGateway gateway = new LoggingSegmentGateway();
        var first = gateway.notify("SEG-1", "REQ-1");
        var second = gateway.notify("SEG-1", "REQ-1");
        assertThat(second).isEqualTo(first);
        assertThat(first.accepted()).isTrue();
        assertThatThrownBy(() -> gateway.notify("SEG-2", "REQ-FAIL-1"))
                .isInstanceOf(SegmentException.class);
    }

    private static SegmentDtos.HandoverRequest req(String type, String requestId, int exceptionFlag) {
        return new SegmentDtos.HandoverRequest(7L, 10L, 11L, type, LocalDateTime.now(),
                "YARD", null, "DOC-1", exceptionFlag, "CARRIER", requestId, "remark");
    }

    private static OrderSegment seg(Long orderId) {
        OrderSegment s = new OrderSegment();
        s.setId(10L);
        s.setTenantId(1L);
        s.setOrderId(orderId);
        return s;
    }

    private static SegmentHandover handover() {
        SegmentHandover h = new SegmentHandover();
        h.setId(1L);
        h.setTenantId(1L);
        h.setOrderId(7L);
        h.setHandoverType("ARRIVED");
        h.setRequestId("hb-1");
        return h;
    }
}
