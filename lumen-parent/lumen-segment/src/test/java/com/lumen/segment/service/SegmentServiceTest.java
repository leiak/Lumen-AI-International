package com.lumen.segment.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.extension.state.StateMachineException;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.order.service.OrderService;
import com.lumen.segment.SegmentErrorCode;
import com.lumen.segment.SegmentException;
import com.lumen.segment.dto.SegmentDtos;
import com.lumen.segment.entity.OrderSegment;
import com.lumen.segment.event.SegmentEvent;
import com.lumen.segment.mapper.OrderSegmentMapper;
import com.lumen.segment.service.impl.SegmentServiceImpl;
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

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SegmentServiceTest {

    @Mock private OrderSegmentMapper mapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private StateMachineEngine stateMachineEngine;
    @Mock private EventBus eventBus;
    @Mock private OrderService orderService;

    private SegmentService service;

    @BeforeEach
    void setUp() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        assistant.setCurrentNamespace(OrderSegment.class.getName());
        TableInfoHelper.initTableInfo(assistant, OrderSegment.class);
        service = new SegmentServiceImpl(mapper, numberGenerator, stateMachineEngine,
                eventBus, orderService);
        when(numberGenerator.generate("SEG")).thenReturn("SEG-000001");
    }

    @Test
    @DisplayName("创建段成功并发 segment.created")
    void createSuccess() {
        when(mapper.selectOne(any())).thenReturn(null);
        when(mapper.selectCount(any())).thenReturn(0L);
        when(mapper.insert(any(OrderSegment.class))).thenReturn(1);

        SegmentDtos.View view = service.create(1L, req("SEA", "req-1"));

        assertThat(view.segmentStatus()).isEqualTo("PENDING");
        assertThat(view.segmentNoLabel()).isEqualTo("SEG-000001");
        verify(eventBus, times(1)).publish(any());
    }

    @Test
    @DisplayName("request_id 幂等：命中既有段不重复创建不发事件")
    void createIdempotent() {
        when(mapper.selectOne(any())).thenReturn(seg("PENDING"));

        service.create(1L, req("SEA", "req-1"));
        service.create(1L, req("SEA", "req-1"));

        verify(mapper, never()).insert(any(OrderSegment.class));
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("非法运输模式拒绝")
    void invalidModeRejected() {
        assertThatThrownBy(() -> service.create(1L, req("SPACE", "req-2")))
                .isInstanceOf(SegmentException.class)
                .extracting(e -> ((SegmentException) e).getErrorCode().getCode())
                .isEqualTo(SegmentErrorCode.MODE_INVALID.getCode());
    }

    @Test
    @DisplayName("段序号重复拒绝")
    void duplicateSegmentNoRejected() {
        when(mapper.selectOne(any())).thenReturn(null);
        when(mapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> service.create(1L, req("SEA", "req-3")))
                .isInstanceOf(SegmentException.class)
                .extracting(e -> ((SegmentException) e).getErrorCode().getCode())
                .isEqualTo(SegmentErrorCode.SEGMENT_NO_DUPLICATED.getCode());
    }

    @Test
    @DisplayName("推进 PICKED→IN_TRANSIT 发 segment.departed，CAS 用流转前状态")
    void advancePublishesEvent() {
        when(mapper.selectOne(any())).thenReturn(seg("PICKED"));
        when(mapper.update(any(), any(com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper.class))).thenReturn(1);

        SegmentDtos.View view = service.advance(1L, 10L,
                new SegmentDtos.AdvanceRequest("depart", "departed", "adv-1"));

        assertThat(view.segmentStatus()).isEqualTo("IN_TRANSIT");
        ArgumentCaptor<com.lumen.extension.outbox.DomainEvent> cap =
                ArgumentCaptor.forClass(com.lumen.extension.outbox.DomainEvent.class);
        verify(eventBus).publish(cap.capture());
        assertThat(cap.getValue().eventType()).isEqualTo(SegmentEvent.DEPARTED);
        verify(stateMachineEngine).assertTransition("SEGMENT", "PICKED", "IN_TRANSIT");
    }

    @Test
    @DisplayName("非法状态转换拒绝")
    void illegalTransitionRejected() {
        when(mapper.selectOne(any())).thenReturn(seg("DELIVERED"));
        org.mockito.Mockito.doThrow(new StateMachineException("illegal"))
                .when(stateMachineEngine).assertTransition(anyString(), anyString(), anyString());

        assertThatThrownBy(() -> service.advance(1L, 10L,
                new SegmentDtos.AdvanceRequest("pick", "x", "adv-2")))
                .isInstanceOf(StateMachineException.class);
        verify(mapper, never()).update(any(), any(com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("CAS 失败抛状态转换异常")
    void casFailureRejected() {
        when(mapper.selectOne(any())).thenReturn(seg("PICKED"));
        when(mapper.update(any(), any(com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper.class))).thenReturn(0);

        assertThatThrownBy(() -> service.advance(1L, 10L,
                new SegmentDtos.AdvanceRequest("depart", "x", "adv-3")))
                .isInstanceOf(SegmentException.class)
                .extracting(e -> ((SegmentException) e).getErrorCode().getCode())
                .isEqualTo(SegmentErrorCode.STATE_TRANSITION_INVALID.getCode());
    }

    @Test
    @DisplayName("取消段 PENDING→CANCELLED 发 segment.cancelled")
    void cancelPublishesEvent() {
        when(mapper.selectOne(any())).thenReturn(seg("PENDING"));
        when(mapper.update(any(), any(com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper.class))).thenReturn(1);

        SegmentDtos.View view = service.cancel(1L, 10L, "cancelled");

        assertThat(view.segmentStatus()).isEqualTo("CANCELLED");
        ArgumentCaptor<com.lumen.extension.outbox.DomainEvent> cap =
                ArgumentCaptor.forClass(com.lumen.extension.outbox.DomainEvent.class);
        verify(eventBus).publish(cap.capture());
        assertThat(cap.getValue().eventType()).isEqualTo(SegmentEvent.CANCELLED);
    }

    private static SegmentDtos.CreateRequest req(String mode, String requestId) {
        return new SegmentDtos.CreateRequest(7L, 1, mode, 11L, 12L, 13L,
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 5), requestId, "remark");
    }

    private static OrderSegment seg(String status) {
        OrderSegment s = new OrderSegment();
        s.setId(10L);
        s.setTenantId(1L);
        s.setOrderId(7L);
        s.setSegmentNo(1);
        s.setSegmentNoLabel("SEG-000001");
        s.setSegmentMode("SEA");
        s.setSegmentStatus(status);
        s.setRequestId("req-1");
        return s;
    }

    // ================================================================
    // 4.40 客户侧段详情 getOwned
    // ================================================================

    @Test
    @DisplayName("getOwned: 同客户返回段视图")
    void getOwned_sameCustomer_returnsView() {
        when(mapper.selectOne(any())).thenReturn(seg("PICKED"));
        when(orderService.getOwned(7L, 77L)).thenReturn(org.mockito.Mockito.mock(
                com.lumen.order.dto.OrderDetailView.class));

        SegmentDtos.View view = service.getOwned(1L, 10L, 77L);

        assertThat(view.id()).isEqualTo(10L);
        assertThat(view.orderId()).isEqualTo(7L);
        verify(orderService).getOwned(7L, 77L);
    }

    @Test
    @DisplayName("getOwned: 跨客户抛 CUSTOMER_MISMATCH 且不返回段内容")
    void getOwned_otherCustomer_throwsMismatch() {
        when(mapper.selectOne(any())).thenReturn(seg("PICKED"));
        when(orderService.getOwned(7L, 88L)).thenThrow(
                new com.lumen.order.exception.OrderException(
                        com.lumen.order.error.OrderErrorCode.ORDER_NOT_FOUND));

        assertThatThrownBy(() -> service.getOwned(1L, 10L, 88L))
                .isInstanceOf(SegmentException.class)
                .hasMessageContaining("不属于当前客户");
        verify(orderService).getOwned(7L, 88L);
    }

    @Test
    @DisplayName("getOwned: 段不存在抛 NOT_FOUND 且不查归属")
    void getOwned_missingSegment_throwsNotFound() {
        when(mapper.selectOne(any())).thenReturn(null);

        assertThatThrownBy(() -> service.getOwned(1L, 999L, 77L))
                .isInstanceOf(SegmentException.class);
        verify(orderService, never()).getOwned(any(), any());
    }

    @Test
    @DisplayName("list：按状态/委托单/运输模式过滤并按 id 倒序")
    void listFilters() {
        when(mapper.selectList(any())).thenReturn(java.util.List.of());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<OrderSegment>> cap =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        service.list(1L, "PICKED", 7L, "SEA");
        verify(mapper).selectList(cap.capture());

        var wrapper = cap.getValue();
        // eq 的值惰性写入 paramNameValuePairs，先渲染 SQL 片段。
        String sql = wrapper.getSqlSegment();
        assertThat(wrapper.getParamNameValuePairs().values()).contains(1L, "PICKED", 7L, "SEA");
        assertThat(sql.toUpperCase()).contains("ORDER BY", "DESC");
    }
}
