package com.lumen.cs.listener;

import com.lumen.cs.dto.CrmTicketDtos;
import com.lumen.cs.entity.WmsDeliveryExceptionView;
import com.lumen.cs.mapper.CrmTicketMapper;
import com.lumen.cs.mapper.OrderViewMapper;
import com.lumen.cs.mapper.WmsDeliveryExceptionViewMapper;
import com.lumen.cs.service.CrmTicketService;
import com.lumen.dispatch.event.ExceptionEscalatedEvent;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 4.66 — 派送异常升级 → 自动建 CS 工单（exceptionId 幂等）。 */
@ExtendWith(MockitoExtension.class)
@DisplayName("DeliveryExceptionTicketLinkListener 单元测试 (4.66)")
class DeliveryExceptionTicketLinkListenerTest {

    private static final long TENANT = 1L;
    private static final long EXCEPTION_ID = 8100L;
    private static final long ORDER_ID = 77L;
    private static final long CUSTOMER_ID = 42L;

    @Mock private CrmTicketService ticketService;
    @Mock private CrmTicketMapper ticketMapper;
    @Mock private WmsDeliveryExceptionViewMapper exceptionViewMapper;
    @Mock private OrderViewMapper orderViewMapper;

    private DeliveryExceptionTicketLinkListener listener;

    @BeforeEach
    void setUp() {
        listener = new DeliveryExceptionTicketLinkListener(
                ticketService, ticketMapper, exceptionViewMapper, orderViewMapper);
    }

    private ExceptionEscalatedEvent event(String severity) {
        return new ExceptionEscalatedEvent(TENANT, EXCEPTION_ID, "L1", "L2", severity, 120L, "cs_sup");
    }

    private WmsDeliveryExceptionView exception() {
        WmsDeliveryExceptionView view = new WmsDeliveryExceptionView();
        view.setId(EXCEPTION_ID);
        view.setTenantId(TENANT);
        view.setOrderId(ORDER_ID);
        view.setType("DAMAGE");
        view.setStatus("OPEN");
        return view;
    }

    @Test
    @DisplayName("首次升级 → 自动建单：COMPLAINT/OTHER、severity→priority 映射、订单/客户勾稽")
    void onEvent_createsTicket_withMapping() {
        when(ticketMapper.selectCount(any(Wrapper.class))).thenReturn(0L);
        when(exceptionViewMapper.selectById(EXCEPTION_ID)).thenReturn(exception());
        when(orderViewMapper.selectCustomerId(TENANT, ORDER_ID)).thenReturn(CUSTOMER_ID);

        listener.onExceptionEscalated(event("HIGH"));

        ArgumentCaptor<CrmTicketDtos.CreateRequest> cap =
                ArgumentCaptor.forClass(CrmTicketDtos.CreateRequest.class);
        verify(ticketService).create(eq(TENANT), any(), cap.capture());
        CrmTicketDtos.CreateRequest req = cap.getValue();
        assertThat(req.title()).contains(String.valueOf(EXCEPTION_ID));
        assertThat(req.ticketType()).isEqualTo("COMPLAINT");
        assertThat(req.source()).isEqualTo("OTHER");
        assertThat(req.priority()).isEqualTo("HIGH");
        assertThat(req.customerId()).isEqualTo(CUSTOMER_ID);
        assertThat(req.orderId()).isEqualTo(ORDER_ID);
        assertThat(req.exceptionId()).isEqualTo(EXCEPTION_ID);
    }

    @Test
    @DisplayName("severity 映射：MEDIUM→NORMAL、LOW→LOW、未知→NORMAL")
    void onEvent_severityMapping() {
        when(ticketMapper.selectCount(any(Wrapper.class))).thenReturn(0L);
        when(exceptionViewMapper.selectById(EXCEPTION_ID)).thenReturn(exception());
        when(orderViewMapper.selectCustomerId(any(), any())).thenReturn(CUSTOMER_ID);

        listener.onExceptionEscalated(event("MEDIUM"));
        listener.onExceptionEscalated(event("LOW"));
        listener.onExceptionEscalated(event(null));

        ArgumentCaptor<CrmTicketDtos.CreateRequest> cap =
                ArgumentCaptor.forClass(CrmTicketDtos.CreateRequest.class);
        verify(ticketService, org.mockito.Mockito.times(3)).create(eq(TENANT), any(), cap.capture());
        assertThat(cap.getAllValues().get(0).priority()).isEqualTo("NORMAL");
        assertThat(cap.getAllValues().get(1).priority()).isEqualTo("LOW");
        assertThat(cap.getAllValues().get(2).priority()).isEqualTo("NORMAL");
    }

    @Test
    @DisplayName("该异常已有工单 → 跳过不重复建（at-least-once 重投防重）")
    void onEvent_existingTicket_skips() {
        when(ticketMapper.selectCount(any(Wrapper.class))).thenReturn(1L);

        listener.onExceptionEscalated(event("HIGH"));

        verify(ticketService, never()).create(any(), any(), any());
        verify(exceptionViewMapper, never()).selectById(any());
    }

    @Test
    @DisplayName("异常工单不存在 → 仍建单（orderId/customerId 留空）")
    void onEvent_exceptionMissing_createsWithoutOrder() {
        when(ticketMapper.selectCount(any(Wrapper.class))).thenReturn(0L);
        when(exceptionViewMapper.selectById(EXCEPTION_ID)).thenReturn(null);

        listener.onExceptionEscalated(event("URGENT"));

        ArgumentCaptor<CrmTicketDtos.CreateRequest> cap =
                ArgumentCaptor.forClass(CrmTicketDtos.CreateRequest.class);
        verify(ticketService).create(eq(TENANT), any(), cap.capture());
        assertThat(cap.getValue().orderId()).isNull();
        assertThat(cap.getValue().customerId()).isNull();
        verify(orderViewMapper, never()).selectCustomerId(any(), any());
    }

    @Test
    @DisplayName("客户解析失败 → customerId 留空降级建单；建单异常被吞掉不反抛")
    void onEvent_degradeAndSwallow() {
        when(ticketMapper.selectCount(any(Wrapper.class))).thenReturn(0L);
        when(exceptionViewMapper.selectById(EXCEPTION_ID)).thenReturn(exception());
        when(orderViewMapper.selectCustomerId(TENANT, ORDER_ID)).thenReturn(null);

        listener.onExceptionEscalated(event("HIGH"));

        ArgumentCaptor<CrmTicketDtos.CreateRequest> cap =
                ArgumentCaptor.forClass(CrmTicketDtos.CreateRequest.class);
        verify(ticketService).create(eq(TENANT), any(), cap.capture());
        assertThat(cap.getValue().customerId()).isNull();

        // 建单抛异常 → guard 吞掉
        doThrow(new RuntimeException("db down")).when(ticketService)
                .create(any(), any(), any());
        assertThatCode(() -> listener.onExceptionEscalated(event("HIGH"))).doesNotThrowAnyException();
    }
}
