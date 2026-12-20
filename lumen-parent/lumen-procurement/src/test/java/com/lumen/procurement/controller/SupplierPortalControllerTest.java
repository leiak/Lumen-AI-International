package com.lumen.procurement.controller;

import com.lumen.common.api.R;
import com.lumen.procurement.ProcurementException;
import com.lumen.finance.dto.PayableDtos;
import com.lumen.finance.service.PayableService;
import com.lumen.procurement.dto.ProcurementDtos;
import com.lumen.procurement.security.SupplierContext;
import com.lumen.procurement.service.PurchaseContractService;
import com.lumen.procurement.service.PurchaseOrderService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 4.48 供应商门户只读端点单测：supplierId 强制隔离 + 详情越权 404 + 权限注解. */
@ExtendWith(MockitoExtension.class)
class SupplierPortalControllerTest {

    private static final long TENANT = 1L;
    private static final long SUPPLIER = 7L;

    @Mock PurchaseContractService contractService;
    @Mock PurchaseOrderService orderService;
    @Mock PayableService payableService;

    @InjectMocks SupplierPortalController controller;

    @BeforeEach
    void setUp() {
        com.lumen.common.tenant.TenantContext.set(TENANT);
        SupplierContext.set(42L, SUPPLIER);
    }

    @AfterEach
    void tearDown() {
        SupplierContext.clear();
        com.lumen.common.tenant.TenantContext.clear();
    }

    @Test
    @DisplayName("GET /contracts：按 SupplierContext 过滤，忽略 query 的 supplierId")
    void contracts_usesContextSupplier() {
        when(contractService.listBySupplier(TENANT, SUPPLIER)).thenReturn(List.of());

        R<List<ProcurementDtos.ContractView>> res = controller.contracts(null);

        assertThat(res.getData()).isEmpty();
        verify(contractService).listBySupplier(TENANT, SUPPLIER);
    }

    @Test
    @DisplayName("GET /orders：按 SupplierContext 过滤")
    void orders_usesContextSupplier() {
        when(orderService.listBySupplier(TENANT, SUPPLIER, "CONFIRMED")).thenReturn(List.of());

        R<List<ProcurementDtos.OrderView>> res = controller.orders("CONFIRMED");

        assertThat(res.getData()).isEmpty();
        verify(orderService).listBySupplier(TENANT, SUPPLIER, "CONFIRMED");
    }

    @Test
    @DisplayName("GET /payables：按 SupplierContext 过滤，忽略外部 supplierId")
    void payables_usesContextSupplier() {
        when(payableService.list(TENANT, null, SUPPLIER)).thenReturn(List.of());

        R<List<PayableDtos.View>> res = controller.payables(null);

        assertThat(res.getData()).isEmpty();
        verify(payableService).list(TENANT, null, SUPPLIER);
    }

    @Test
    @DisplayName("GET /contracts/{id}：跨供应商访问被拒")
    void contractDetail_crossSupplierRejected() {
        when(contractService.get(TENANT, 100L)).thenReturn(contract(100L, 8L));

        assertThatThrownBy(() -> controller.contract(100L)).isInstanceOf(ProcurementException.class);
    }

    @Test
    @DisplayName("GET /contracts/{id}：本供应商可访问")
    void contractDetail_ownSupplierAllowed() {
        when(contractService.get(TENANT, 100L)).thenReturn(contract(100L, SUPPLIER));

        R<ProcurementDtos.ContractView> res = controller.contract(100L);
        assertThat(res.getData()).isNotNull();
    }

    @Test
    @DisplayName("GET /orders/{id}：跨供应商访问被拒")
    void orderDetail_crossSupplierRejected() {
        when(orderService.get(TENANT, 200L)).thenReturn(order(200L, 8L));

        assertThatThrownBy(() -> controller.order(200L)).isInstanceOf(ProcurementException.class);
    }

    @Test
    @DisplayName("所有只读端点带 supplier:*:view 权限注解")
    void readEndpoints_annotations() throws Exception {
        assertPerm("contracts", "hasAuthority('supplier:contract:view')", String.class);
        assertPerm("contract", "hasAuthority('supplier:contract:view')", Long.class);
        assertPerm("orders", "hasAuthority('supplier:order:view')", String.class);
        assertPerm("order", "hasAuthority('supplier:order:view')", Long.class);
        assertPerm("payables", "hasAuthority('supplier:payable:view')", String.class);
    }

    private void assertPerm(String name, String expected, Class<?> argType) throws Exception {
        Method m = SupplierPortalController.class.getMethod(name, argType);
        PreAuthorize ann = m.getAnnotation(PreAuthorize.class);
        assertThat(ann).as(name + " 的 @PreAuthorize").isNotNull();
        assertThat(ann.value()).isEqualTo(expected);
    }

    private static ProcurementDtos.ContractView contract(long id, long supplierId) {
        return new ProcurementDtos.ContractView(id, "C001", supplierId, BigDecimal.TEN, "CNY",
                null, null, "terms", "ACTIVE");
    }

    private static ProcurementDtos.OrderView order(long id, long supplierId) {
        return new ProcurementDtos.OrderView(id, "PO001", 1L, supplierId, 1L, "CONFIRMED",
                BigDecimal.TEN, "CNY", null, null, null, null, List.of());
    }
}
