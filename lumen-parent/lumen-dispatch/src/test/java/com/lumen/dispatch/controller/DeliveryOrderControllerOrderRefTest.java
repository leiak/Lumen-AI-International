package com.lumen.dispatch.controller;

import com.lumen.common.api.R;
import com.lumen.common.audit.Audit;
import com.lumen.dispatch.dto.DeliveryOrderDtos.LinkFreightOrderRequest;
import com.lumen.dispatch.dto.DeliveryOrderDtos.OrderRefVO;
import com.lumen.dispatch.entity.WmsDeliveryOrder;
import com.lumen.dispatch.service.DeliveryOrderService;
import com.lumen.dispatch.service.DispatchEngine;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * DeliveryOrderController 4.39 关联端点契约测试.
 *
 * <p>锁两件事：直接调用委托给 service；注解层权限码 / 路径 / @Audit 与 spec 一致
 * （单元测试不启 Spring，权限注解只能用反射锁）。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("DeliveryOrderController 4.39 order-ref 端点")
class DeliveryOrderControllerOrderRefTest {

    @Mock private DeliveryOrderService deliveryOrderService;
    @Mock private DispatchEngine dispatchEngine;

    @InjectMocks private DeliveryOrderController controller;

    @Test
    @DisplayName("GET /{id}/order-ref 委托 getOrderRef 并包装为 OrderRefVO")
    void getOrderRef_delegates() {
        when(deliveryOrderService.getOrderRef(7L)).thenReturn(555L);

        R<OrderRefVO> res = controller.getOrderRef(7L);

        assertThat(res.getCode()).isZero();
        assertThat(res.getData().getFreightOrderId()).isEqualTo(555L);
        verify(deliveryOrderService).getOrderRef(7L);
    }

    @Test
    @DisplayName("GET /{id}/order-ref 未关联时 freightOrderId 为 null")
    void getOrderRef_unlinked_returnsNullField() {
        when(deliveryOrderService.getOrderRef(7L)).thenReturn(null);

        R<OrderRefVO> res = controller.getOrderRef(7L);

        assertThat(res.getData()).isNotNull();
        assertThat(res.getData().getFreightOrderId()).isNull();
    }

    @Test
    @DisplayName("PUT /{id}/order-ref 委托 linkOrderRef 并返回更新后的配送单")
    void linkOrderRef_delegates() {
        LinkFreightOrderRequest req = new LinkFreightOrderRequest();
        req.setFreightOrderId(555L);
        WmsDeliveryOrder updated = new WmsDeliveryOrder();
        updated.setId(7L);
        updated.setFreightOrderId(555L);
        when(deliveryOrderService.linkOrderRef(7L, 555L)).thenReturn(updated);

        R<WmsDeliveryOrder> res = controller.linkOrderRef(7L, req);

        assertThat(res.getCode()).isZero();
        assertThat(res.getData().getFreightOrderId()).isEqualTo(555L);
        verify(deliveryOrderService).linkOrderRef(7L, 555L);
    }

    @Test
    @DisplayName("PUT /{id}/order-ref 允许 freightOrderId=null 解除关联")
    void linkOrderRef_nullBody_clears() {
        LinkFreightOrderRequest req = new LinkFreightOrderRequest();
        WmsDeliveryOrder updated = new WmsDeliveryOrder();
        updated.setId(7L);
        when(deliveryOrderService.linkOrderRef(7L, null)).thenReturn(updated);

        R<WmsDeliveryOrder> res = controller.linkOrderRef(7L, req);

        assertThat(res.getData().getFreightOrderId()).isNull();
        verify(deliveryOrderService).linkOrderRef(7L, null);
    }

    @Test
    @DisplayName("注解契约：GET=dispatch:order:list；PUT=dispatch:order:update + @Audit(linkOrder)")
    void annotations_bindExpectedPathsAndAuthorities() throws Exception {
        Method get = DeliveryOrderController.class.getMethod("getOrderRef", Long.class);
        assertThat(get.getAnnotation(GetMapping.class).value()).containsExactly("/{id}/order-ref");
        assertThat(get.getAnnotation(PreAuthorize.class).value())
                .isEqualTo("hasAuthority('dispatch:order:list')");

        Method put = DeliveryOrderController.class.getMethod(
                "linkOrderRef", Long.class, LinkFreightOrderRequest.class);
        assertThat(put.getAnnotation(PutMapping.class).value()).containsExactly("/{id}/order-ref");
        assertThat(put.getAnnotation(PreAuthorize.class).value())
                .isEqualTo("hasAuthority('dispatch:order:update')");
        Audit audit = put.getAnnotation(Audit.class);
        assertThat(audit).isNotNull();
        assertThat(audit.action()).isEqualTo("linkOrder");
        assertThat(audit.resource()).isEqualTo("dispatch_order");
    }
}
