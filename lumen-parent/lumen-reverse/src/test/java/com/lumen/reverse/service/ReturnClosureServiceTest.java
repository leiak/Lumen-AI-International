package com.lumen.reverse.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.reverse.ReverseErrorCode;
import com.lumen.reverse.ReverseException;
import com.lumen.reverse.dto.ReverseDtos;
import com.lumen.reverse.entity.ReturnRequest;
import com.lumen.reverse.event.ReverseEvent;
import com.lumen.reverse.mapper.ReturnRequestMapper;
import com.lumen.reverse.service.impl.ReturnClosureServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 退费与关单服务单测. */
@ExtendWith(MockitoExtension.class)
class ReturnClosureServiceTest {
    @Mock private ReturnRequestMapper mapper;
    @Mock private StateMachineEngine stateMachineEngine;
    @Mock private EventBus eventBus;
    @Mock private RefundPort refundPort;
    @Mock private ReturnRejectionPort rejectionPort;

    private ReturnClosureService service;

    @BeforeEach
    void setUp() {
        service = new ReturnClosureServiceImpl(mapper, stateMachineEngine, eventBus,
                refundPort, rejectionPort);
    }

    @Test
    @DisplayName("退费：PROCESSED→REFUNDED + rv.refunded + 退费端口")
    void refund() {
        when(mapper.selectOne(any())).thenReturn(row("PROCESSED"));
        when(mapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        ReverseDtos.RequestView view = service.refund(1L, 5L, new BigDecimal("88.00"));

        assertThat(view.requestStatus()).isEqualTo("REFUNDED");
        verify(refundPort, times(1)).refund(1L, 5L, 1L, new BigDecimal("88.00"));
        ArgumentCaptor<com.lumen.extension.outbox.DomainEvent> captor =
                ArgumentCaptor.forClass(com.lumen.extension.outbox.DomainEvent.class);
        verify(eventBus, times(1)).publish(captor.capture());
        assertThat(captor.getValue().eventType()).isEqualTo(ReverseEvent.RV_REFUNDED);
    }

    @Test
    @DisplayName("退费金额超出收货价值被拒")
    void amountExceedsValue() {
        when(mapper.selectOne(any())).thenReturn(row("PROCESSED"));
        assertThatThrownBy(() -> service.refund(1L, 5L, new BigDecimal("200.00")))
                .isInstanceOf(ReverseException.class)
                .extracting(e -> ((ReverseException) e).getErrorCode().getCode())
                .isEqualTo(ReverseErrorCode.AMOUNT_EXCEEDS_VALUE.getCode());
        verify(refundPort, times(0)).refund(any(), any(), any(), any());
    }

    @Test
    @DisplayName("退费金额非正被拒")
    void nonPositiveAmountRejected() {
        assertThatThrownBy(() -> service.refund(1L, 5L, BigDecimal.ZERO))
                .isInstanceOf(ReverseException.class)
                .extracting(e -> ((ReverseException) e).getErrorCode().getCode())
                .isEqualTo(ReverseErrorCode.PARAM_INVALID.getCode());
    }

    @Test
    @DisplayName("关单：REFUNDED→CLOSED + rv.closed")
    void close() {
        when(mapper.selectOne(any())).thenReturn(row("REFUNDED"));
        when(mapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        ReverseDtos.RequestView view = service.close(1L, 5L);

        assertThat(view.requestStatus()).isEqualTo("CLOSED");
        ArgumentCaptor<com.lumen.extension.outbox.DomainEvent> captor =
                ArgumentCaptor.forClass(com.lumen.extension.outbox.DomainEvent.class);
        verify(eventBus, times(1)).publish(captor.capture());
        assertThat(captor.getValue().eventType()).isEqualTo(ReverseEvent.RV_CLOSED);
    }

    @Test
    @DisplayName("拒签→退运端口回调，不重发 tracking 异常事件")
    void onReject() {
        when(mapper.selectOne(any())).thenReturn(row("EXECUTING"));
        service.onReject(1L, 5L, "拒签");
        verify(rejectionPort, times(1))
                .triggerReturnShipment(1L, 5L, 1L, "拒签");
        verify(eventBus, times(0)).publish(any());
    }

    @Test
    @DisplayName("拒签退运：终态申请（CLOSED/REJECTED）拒绝触发")
    void onRejectClosedRejected() {
        when(mapper.selectOne(any())).thenReturn(row("CLOSED"));
        assertThatThrownBy(() -> service.onReject(1L, 5L, "拒签"))
                .isInstanceOf(ReverseException.class)
                .extracting(e -> ((ReverseException) e).getErrorCode().getCode())
                .isEqualTo(ReverseErrorCode.STATE_TRANSITION_INVALID.getCode());
        verify(rejectionPort, times(0)).triggerReturnShipment(any(), any(), any(), any());
    }

    @Test
    @DisplayName("拒签退运：未关联委托单的申请拒绝触发")
    void onRejectWithoutOrder() {
        ReturnRequest r = row("EXECUTING");
        r.setOrderId(null);
        when(mapper.selectOne(any())).thenReturn(r);
        assertThatThrownBy(() -> service.onReject(1L, 5L, "拒签"))
                .isInstanceOf(ReverseException.class)
                .extracting(e -> ((ReverseException) e).getErrorCode().getCode())
                .isEqualTo(ReverseErrorCode.PARAM_INVALID.getCode());
        verify(rejectionPort, times(0)).triggerReturnShipment(any(), any(), any(), any());
    }

    private static ReturnRequest row(String status) {
        ReturnRequest r = new ReturnRequest();
        r.setId(5L);
        r.setTenantId(1L);
        r.setReturnNo("RTN-001");
        r.setRequestId("req-1");
        r.setCustomerId(9L);
        r.setOrderId(1L);
        r.setReturnType("QUALITY");
        r.setRequestStatus(status);
        r.setReturnQty(BigDecimal.TEN);
        r.setReceivedValue(new BigDecimal("100.00"));
        return r;
    }
}
