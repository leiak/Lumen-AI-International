package com.lumen.reverse.controller;

import com.lumen.common.api.R;
import com.lumen.common.tenant.TenantContext;
import com.lumen.customer.security.CustomerContext;
import com.lumen.reverse.ReverseErrorCode;
import com.lumen.reverse.ReverseException;
import com.lumen.reverse.dto.ReverseDtos;
import com.lumen.reverse.service.ReturnOrderService;
import com.lumen.reverse.service.ReturnRequestService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;

import java.lang.reflect.Method;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Iteration 4.40 — 客户侧质检记录端点契约（先按申请归属校验，再返回质检内容）. */
@ExtendWith(MockitoExtension.class)
@DisplayName("CustomerReverseController 4.40 质检记录端点")
class CustomerReverseControllerInspectionsTest {

    @Mock private ReturnRequestService requestService;
    @Mock private ReturnOrderService orderService;
    @InjectMocks private CustomerReverseController controller;

    @BeforeEach
    void setUp() {
        TenantContext.set(1L);
        CustomerContext.set(9L, 77L);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
        CustomerContext.clear();
    }

    private static ReverseDtos.OrderView order() {
        return new ReverseDtos.OrderView(55L, "RO-1", 900L, "RETURN", "INSPECTING",
                null, null, List.of());
    }

    private static ReverseDtos.InspectionView inspection() {
        return new ReverseDtos.InspectionView(3L, 55L, 8L, "PASS", "RESTOCKED", "ok");
    }

    @Test
    @DisplayName("GET /orders/{id}/inspections 先校验申请归属再返回质检记录")
    void inspections_checksOwnershipThenReturns() {
        when(orderService.get(1L, 55L)).thenReturn(order());
        when(requestService.getOwned(1L, 900L, 77L)).thenReturn(null);
        when(orderService.inspections(1L, 55L)).thenReturn(List.of(inspection()));

        R<List<ReverseDtos.InspectionView>> res = controller.inspections(55L);

        assertThat(res.getCode()).isZero();
        assertThat(res.getData()).hasSize(1);
        assertThat(res.getData().get(0).result()).isEqualTo("PASS");
        verify(requestService).getOwned(1L, 900L, 77L);
        verify(orderService).inspections(1L, 55L);
    }

    @Test
    @DisplayName("跨客户：归属校验抛 CUSTOMER_MISMATCH 且绝不查质检内容")
    void inspections_otherCustomer_doesNotLeak() {
        when(orderService.get(1L, 55L)).thenReturn(order());
        when(requestService.getOwned(1L, 900L, 88L)).thenThrow(
                new ReverseException(ReverseErrorCode.CUSTOMER_MISMATCH));
        CustomerContext.set(9L, 88L);

        assertThatThrownBy(() -> controller.inspections(55L))
                .isInstanceOf(ReverseException.class);
        verify(orderService, never()).inspections(1L, 55L);
    }

    @Test
    @DisplayName("myOrder 仍复用同一归属校验链路（行为等价）")
    void myOrder_stillChecksOwnership() {
        when(orderService.get(1L, 55L)).thenReturn(order());
        when(requestService.getOwned(1L, 900L, 77L)).thenReturn(null);

        R<ReverseDtos.OrderView> res = controller.myOrder(55L);

        assertThat(res.getData().id()).isEqualTo(55L);
        verify(requestService).getOwned(1L, 900L, 77L);
    }

    @Test
    @DisplayName("注解契约：GET /orders/{id}/inspections = customer:reverse:view")
    void annotations_bindExpectedPathAndAuthority() throws Exception {
        Method m = CustomerReverseController.class.getMethod("inspections", Long.class);
        assertThat(m.getAnnotation(GetMapping.class).value())
                .containsExactly("/orders/{id}/inspections");
        assertThat(m.getAnnotation(PreAuthorize.class).value())
                .isEqualTo("hasAuthority('customer:reverse:view')");
    }
}
