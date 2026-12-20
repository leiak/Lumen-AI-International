package com.lumen.procurement.controller;

import com.lumen.common.api.R;
import com.lumen.common.tenant.TenantContext;
import com.lumen.finance.dto.PayableDtos;
import com.lumen.finance.service.PayableService;
import com.lumen.procurement.ProcurementErrorCode;
import com.lumen.procurement.ProcurementException;
import com.lumen.procurement.dto.ProcurementDtos;
import com.lumen.procurement.security.SupplierContext;
import com.lumen.procurement.service.PurchaseContractService;
import com.lumen.procurement.service.PurchaseOrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 4.48 供应商门户只读端点.
 *
 * <p>越权面唯一来源：supplierId 一律从 {@link SupplierContext} 取，绝不接受 query/body 传入。
 * 详情端点对 service 返回对象做 supplierId 二次校验，不匹配抛 404（防 service 层漏隔离）。
 */
@RestController
@RequestMapping("/api/supplier")
@RequiredArgsConstructor
public class SupplierPortalController {

    private final PurchaseContractService contractService;
    private final PurchaseOrderService orderService;
    private final PayableService payableService;

    @GetMapping("/contracts")
    @PreAuthorize("hasAuthority('supplier:contract:view')")
    public R<List<ProcurementDtos.ContractView>> contracts(@RequestParam(required = false) String status) {
        return R.ok(contractService.listBySupplier(TenantContext.require(), SupplierContext.requireSupplierId()));
    }

    @GetMapping("/contracts/{id}")
    @PreAuthorize("hasAuthority('supplier:contract:view')")
    public R<ProcurementDtos.ContractView> contract(@PathVariable Long id) {
        ProcurementDtos.ContractView view = contractService.get(TenantContext.require(), id);
        ensureOwn(view.supplierId());
        return R.ok(view);
    }

    @GetMapping("/orders")
    @PreAuthorize("hasAuthority('supplier:order:view')")
    public R<List<ProcurementDtos.OrderView>> orders(@RequestParam(required = false) String status) {
        return R.ok(orderService.listBySupplier(TenantContext.require(), SupplierContext.requireSupplierId(), status));
    }

    @GetMapping("/orders/{id}")
    @PreAuthorize("hasAuthority('supplier:order:view')")
    public R<ProcurementDtos.OrderView> order(@PathVariable Long id) {
        ProcurementDtos.OrderView view = orderService.get(TenantContext.require(), id);
        ensureOwn(view.supplierId());
        return R.ok(view);
    }

    @GetMapping("/payables")
    @PreAuthorize("hasAuthority('supplier:payable:view')")
    public R<List<PayableDtos.View>> payables(@RequestParam(required = false) String status) {
        return R.ok(payableService.list(TenantContext.require(), status, SupplierContext.requireSupplierId()));
    }

    private void ensureOwn(Long actualSupplierId) {
        if (actualSupplierId == null || !actualSupplierId.equals(SupplierContext.requireSupplierId())) {
            // 用 ProcurementException (BizException) 而非 AuthException：后者被 Security 链
            // 统一转 401，语义应是「数据不存在/不可见」→ 404。
            throw new ProcurementException(ProcurementErrorCode.SUPPLIER_PORTAL_FORBIDDEN);
        }
    }
}
