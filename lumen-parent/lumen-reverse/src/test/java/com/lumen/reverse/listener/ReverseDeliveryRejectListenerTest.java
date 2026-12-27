package com.lumen.reverse.listener;

import com.lumen.common.tenant.TenantContext;
import com.lumen.dispatch.entity.WmsDeliveryOrder;
import com.lumen.dispatch.event.DeliveryExceptionStateChangedEvent;
import com.lumen.dispatch.mapper.WmsDeliveryOrderMapper;
import com.lumen.reverse.dto.ReverseDtos;
import com.lumen.reverse.service.RejectShipmentService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 4.53 派送拒签事件监听器单测. */
@ExtendWith(MockitoExtension.class)
class ReverseDeliveryRejectListenerTest {

    @Mock private WmsDeliveryOrderMapper deliveryOrderMapper;
    @Mock private RejectShipmentService rejectShipmentService;

    private ReverseDeliveryRejectListener listener;

    @BeforeEach
    void setUp() {
        listener = new ReverseDeliveryRejectListener(deliveryOrderMapper, rejectShipmentService);
        TenantContext.clear();
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("REJECTED 新建事件 → 解析派送单委托单/客户并触发退运，完成后恢复租户上下文")
    void rejectedCreateTriggers() {
        TenantContext.set(9L);
        WmsDeliveryOrder delivery = delivery(300L, 900L, 77L);
        when(deliveryOrderMapper.selectById(anyLong())).thenAnswer(inv -> {
            assertThat(TenantContext.get()).isEqualTo(1L);
            return delivery;
        });
        when(rejectShipmentService.triggerFromDeliveryReject(1L, 501L, 77L, 900L, "客户拒签"))
                .thenReturn(new ReverseDtos.RequestView(10L, "RTN-1", "REJECT-DLV:501",
                        77L, 900L, "REJECT", "客户拒签", null, "EXECUTING", 0L, 77L, null));

        listener.onDeliveryExceptionStateChanged(event("REJECTED", null, "OPEN", "客户拒签"));

        verify(rejectShipmentService).triggerFromDeliveryReject(1L, 501L, 77L, 900L, "客户拒签");
        assertThat(TenantContext.get()).isEqualTo(9L);
    }

    @Test
    @DisplayName("非拒签类型 DAMAGE 不触发")
    void nonRejectedIgnored() {
        listener.onDeliveryExceptionStateChanged(event("DAMAGE", null, "OPEN", "破损"));

        verifyNoInteractions(deliveryOrderMapper, rejectShipmentService);
    }

    @Test
    @DisplayName("reopen（fromState=CLOSED → OPEN）不重复触发")
    void reopenIgnored() {
        listener.onDeliveryExceptionStateChanged(event("REJECTED", "CLOSED", "OPEN", "重开"));

        verifyNoInteractions(deliveryOrderMapper, rejectShipmentService);
    }

    @Test
    @DisplayName("非 OPEN 目标态（investigate）不触发")
    void nonOpenTargetIgnored() {
        listener.onDeliveryExceptionStateChanged(event("REJECTED", null, "INVESTIGATING", "调查"));

        verifyNoInteractions(deliveryOrderMapper, rejectShipmentService);
    }

    @Test
    @DisplayName("派送单不存在 → 跳过")
    void deliveryOrderMissingSkipped() {
        when(deliveryOrderMapper.selectById(300L)).thenReturn(null);

        listener.onDeliveryExceptionStateChanged(event("REJECTED", null, "OPEN", "客户拒签"));

        verifyNoInteractions(rejectShipmentService);
        assertThat(TenantContext.get()).isNull();
    }

    @Test
    @DisplayName("派送单未关联委托单 → 跳过")
    void deliveryWithoutFreightOrderSkipped() {
        when(deliveryOrderMapper.selectById(300L)).thenReturn(delivery(300L, null, 77L));

        listener.onDeliveryExceptionStateChanged(event("REJECTED", null, "OPEN", "客户拒签"));

        verifyNoInteractions(rejectShipmentService);
    }

    @Test
    @DisplayName("派送单无客户 → 跳过")
    void deliveryWithoutCustomerSkipped() {
        when(deliveryOrderMapper.selectById(300L)).thenReturn(delivery(300L, 900L, null));

        listener.onDeliveryExceptionStateChanged(event("REJECTED", null, "OPEN", "客户拒签"));

        verifyNoInteractions(rejectShipmentService);
    }

    private static DeliveryExceptionStateChangedEvent event(String type, String from, String to, String desc) {
        return new DeliveryExceptionStateChangedEvent(1L, 501L, 300L, type, from, to,
                from == null ? "create" : "reopen", null, desc, "tester");
    }

    private static WmsDeliveryOrder delivery(Long id, Long freightOrderId, Long customerId) {
        WmsDeliveryOrder o = new WmsDeliveryOrder();
        o.setId(id);
        o.setTenantId(1L);
        o.setFreightOrderId(freightOrderId);
        o.setCustomerId(customerId);
        return o;
    }
}
