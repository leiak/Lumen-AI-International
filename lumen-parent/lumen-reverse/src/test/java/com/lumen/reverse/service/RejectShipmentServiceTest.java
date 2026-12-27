package com.lumen.reverse.service;

import com.lumen.reverse.ReverseErrorCode;
import com.lumen.reverse.ReverseException;
import com.lumen.reverse.dto.ReverseDtos;
import com.lumen.reverse.service.impl.RejectShipmentServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 4.53 拒签自动退运编排单测. */
@ExtendWith(MockitoExtension.class)
class RejectShipmentServiceTest {

    @Mock private ReturnRequestService requestService;
    @Mock private ReturnOrderService orderService;
    @Mock private ReturnRejectionPort rejectionPort;

    private RejectShipmentService service;

    @BeforeEach
    void setUp() {
        service = new RejectShipmentServiceImpl(requestService, orderService, rejectionPort);
    }

    @Test
    @DisplayName("DRAFT 自动走完 submit→approve→dispatch→generate→端口")
    void draftFullFlow() {
        when(requestService.create(eq(1L), any())).thenReturn(view("DRAFT", null));
        when(requestService.submit(1L, 10L)).thenReturn(view("PENDING_APPROVAL", null));
        when(requestService.approve(eq(1L), eq(10L), any())).thenReturn(view("APPROVED", null));
        when(requestService.dispatch(1L, 10L)).thenReturn(view("EXECUTING", null));
        when(requestService.get(1L, 10L)).thenReturn(view("EXECUTING", 77L));

        ReverseDtos.RequestView result = service.triggerFromDeliveryReject(1L, 501L, 77L, 900L, "客户拒签");

        ArgumentCaptor<ReverseDtos.CreateRequest> create = ArgumentCaptor.forClass(ReverseDtos.CreateRequest.class);
        verify(requestService).create(eq(1L), create.capture());
        assertThat(create.getValue().requestId()).isEqualTo("REJECT-DLV:501");
        assertThat(create.getValue().customerId()).isEqualTo(77L);
        assertThat(create.getValue().orderId()).isEqualTo(900L);
        assertThat(create.getValue().returnType()).isEqualTo("REJECT");
        assertThat(create.getValue().reasonCode()).isEqualTo("DELIVERY_REJECT");
        assertThat(create.getValue().reason()).isEqualTo("客户拒签");
        assertThat(create.getValue().returnQty()).isNull();

        ArgumentCaptor<ReverseDtos.DecisionRequest> decision =
                ArgumentCaptor.forClass(ReverseDtos.DecisionRequest.class);
        verify(requestService).approve(eq(1L), eq(10L), decision.capture());
        assertThat(decision.getValue().approverId()).isEqualTo(0L);
        assertThat(decision.getValue().reason()).isEqualTo("派送拒签自动退运");

        verify(requestService).submit(1L, 10L);
        verify(requestService).dispatch(1L, 10L);
        verify(orderService).generate(1L, 10L);
        verify(rejectionPort, times(1)).triggerReturnShipment(1L, 10L, 900L, "客户拒签");
        assertThat(result.requestStatus()).isEqualTo("EXECUTING");
        assertThat(result.returnOrderId()).isEqualTo(77L);
    }

    @Test
    @DisplayName("中间态 PENDING_APPROVAL 续跑：跳过 submit，其余补齐")
    void resumeFromPendingApproval() {
        when(requestService.create(eq(1L), any())).thenReturn(view("PENDING_APPROVAL", null));
        when(requestService.approve(eq(1L), eq(10L), any())).thenReturn(view("APPROVED", null));
        when(requestService.dispatch(1L, 10L)).thenReturn(view("EXECUTING", null));
        when(requestService.get(1L, 10L)).thenReturn(view("EXECUTING", 77L));

        service.triggerFromDeliveryReject(1L, 501L, 77L, 900L, "客户拒签");

        verify(requestService, never()).submit(anyLong(), anyLong());
        verify(requestService).approve(eq(1L), eq(10L), any());
        verify(requestService).dispatch(1L, 10L);
        verify(orderService).generate(1L, 10L);
        verify(rejectionPort).triggerReturnShipment(1L, 10L, 900L, "客户拒签");
    }

    @Test
    @DisplayName("重放：已在 EXECUTING 且有逆向单，不再流转/不再生成，端口幂等重调")
    void alreadyExecutingIdempotent() {
        when(requestService.create(eq(1L), any())).thenReturn(view("EXECUTING", 77L));
        when(requestService.get(1L, 10L)).thenReturn(view("EXECUTING", 77L));

        ReverseDtos.RequestView result = service.triggerFromDeliveryReject(1L, 501L, 77L, 900L, "客户拒签");

        verify(requestService, never()).submit(anyLong(), anyLong());
        verify(requestService, never()).approve(anyLong(), anyLong(), any());
        verify(requestService, never()).dispatch(anyLong(), anyLong());
        verify(orderService, never()).generate(anyLong(), anyLong());
        verify(rejectionPort, times(1)).triggerReturnShipment(1L, 10L, 900L, "客户拒签");
        assertThat(result.returnOrderId()).isEqualTo(77L);
    }

    @Test
    @DisplayName("终态 CLOSED/REJECTED 跳过联动，不触达端口")
    void terminalSkips() {
        when(requestService.create(eq(1L), any())).thenReturn(view("CLOSED", 77L));

        ReverseDtos.RequestView result = service.triggerFromDeliveryReject(1L, 501L, 77L, 900L, "客户拒签");

        assertThat(result.requestStatus()).isEqualTo("CLOSED");
        verifyNoInteractions(orderService, rejectionPort);
        verify(requestService, never()).submit(anyLong(), anyLong());
        verify(requestService, never()).dispatch(anyLong(), anyLong());
    }

    @Test
    @DisplayName("拒签理由空白时回退默认文案")
    void blankReasonFallsBack() {
        when(requestService.create(eq(1L), any())).thenReturn(view("EXECUTING", 77L));
        when(requestService.get(1L, 10L)).thenReturn(view("EXECUTING", 77L));

        service.triggerFromDeliveryReject(1L, 501L, 77L, 900L, "   ");

        ArgumentCaptor<ReverseDtos.CreateRequest> create = ArgumentCaptor.forClass(ReverseDtos.CreateRequest.class);
        verify(requestService).create(eq(1L), create.capture());
        assertThat(create.getValue().reason()).isEqualTo("派送拒签");
        verify(rejectionPort).triggerReturnShipment(1L, 10L, 900L, "派送拒签");
    }

    @Test
    @DisplayName("前置参数缺失直接拒绝")
    void invalidArgsRejected() {
        for (Object[] args : List.of(
                new Object[]{null, 501L, 77L, 900L},
                new Object[]{1L, null, 77L, 900L},
                new Object[]{1L, 501L, null, 900L},
                new Object[]{1L, 501L, 77L, null})) {
            assertThatThrownBy(() -> service.triggerFromDeliveryReject(
                    (Long) args[0], (Long) args[1], (Long) args[2], (Long) args[3], "拒签"))
                    .isInstanceOf(ReverseException.class)
                    .extracting(e -> ((ReverseException) e).getErrorCode().getCode())
                    .isEqualTo(ReverseErrorCode.PARAM_INVALID.getCode());
        }
        verifyNoInteractions(requestService, orderService, rejectionPort);
    }

    private static ReverseDtos.RequestView view(String status, Long returnOrderId) {
        return new ReverseDtos.RequestView(10L, "RTN-001", "REJECT-DLV:501", 77L, 900L,
                "REJECT", "客户拒签", null, status, status.equals("APPROVED") ? 0L : null,
                returnOrderId, null);
    }
}
