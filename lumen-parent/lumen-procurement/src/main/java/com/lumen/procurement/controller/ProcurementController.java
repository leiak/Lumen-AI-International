package com.lumen.procurement.controller;

import com.lumen.common.api.R;
import com.lumen.common.tenant.TenantContext;
import com.lumen.procurement.ProcurementErrorCode;
import com.lumen.procurement.ProcurementException;
import com.lumen.procurement.dto.ProcurementDtos;
import com.lumen.procurement.service.PurchaseContractService;
import com.lumen.procurement.service.PurchaseOrderService;
import com.lumen.procurement.service.PurchaseRequestService;
import com.lumen.procurement.service.PurchaseSupplierService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 管理端采购供应接口：供应商/合同/采购申请审批/订单/收货/关单. */
@RestController
@RequestMapping("/api/v1/procurement")
@RequiredArgsConstructor
public class ProcurementController {

    private final PurchaseSupplierService supplierService;
    private final PurchaseContractService contractService;
    private final PurchaseRequestService requestService;
    private final PurchaseOrderService orderService;

    // ---------------------------- 供应商 ----------------------------
    @PostMapping("/suppliers")
    @PreAuthorize("hasAuthority('purchase:supplier')")
    public R<ProcurementDtos.SupplierView> createSupplier(
            @Valid @RequestBody ProcurementDtos.CreateSupplierRequest body) {
        return R.ok(supplierService.create(tenant(), body));
    }

    @GetMapping("/suppliers")
    @PreAuthorize("hasAuthority('purchase:view')")
    public R<List<ProcurementDtos.SupplierView>> suppliers(@RequestParam(required = false) String status) {
        return R.ok(supplierService.list(tenant(), status));
    }

    @GetMapping("/suppliers/{id}")
    @PreAuthorize("hasAuthority('purchase:view')")
    public R<ProcurementDtos.SupplierView> supplier(@PathVariable Long id) {
        return R.ok(supplierService.get(tenant(), id));
    }

    @PostMapping("/suppliers/{id}/status")
    @PreAuthorize("hasAuthority('purchase:supplier')")
    public R<ProcurementDtos.SupplierView> changeSupplierStatus(@PathVariable Long id,
                                                                @Valid @RequestBody ProcurementDtos.ChangeStatusRequest body) {
        return R.ok(supplierService.changeStatus(tenant(), id, body.status()));
    }

    // ---------------------------- 合同 ----------------------------
    @PostMapping("/contracts")
    @PreAuthorize("hasAuthority('purchase:contract')")
    public R<ProcurementDtos.ContractView> createContract(
            @Valid @RequestBody ProcurementDtos.CreateContractRequest body) {
        return R.ok(contractService.create(tenant(), body));
    }

    @GetMapping("/contracts")
    @PreAuthorize("hasAuthority('purchase:view')")
    public R<List<ProcurementDtos.ContractView>> contracts(
            @RequestParam(required = false) Long supplierId) {
        return R.ok(contractService.listBySupplier(tenant(), supplierId));
    }

    @GetMapping("/contracts/{id}")
    @PreAuthorize("hasAuthority('purchase:view')")
    public R<ProcurementDtos.ContractView> contract(@PathVariable Long id) {
        return R.ok(contractService.get(tenant(), id));
    }

    @PostMapping("/contracts/{id}/activate")
    @PreAuthorize("hasAuthority('purchase:contract')")
    public R<ProcurementDtos.ContractView> activateContract(@PathVariable Long id) {
        return R.ok(contractService.activate(tenant(), id));
    }

    @PostMapping("/contracts/{id}/expire")
    @PreAuthorize("hasAuthority('purchase:contract')")
    public R<ProcurementDtos.ContractView> expireContract(@PathVariable Long id) {
        return R.ok(contractService.expire(tenant(), id));
    }

    @PostMapping("/contracts/{id}/void")
    @PreAuthorize("hasAuthority('purchase:contract')")
    public R<ProcurementDtos.ContractView> voidContract(@PathVariable Long id) {
        return R.ok(contractService.voidContract(tenant(), id));
    }

    // ---------------------------- 采购申请 ----------------------------
    @PostMapping("/requests")
    @PreAuthorize("hasAuthority('purchase:request')")
    public R<ProcurementDtos.RequestView> createRequest(
            @Valid @RequestBody ProcurementDtos.CreateRequestRequest body) {
        return R.ok(requestService.create(tenant(), body));
    }

    @GetMapping("/requests")
    @PreAuthorize("hasAuthority('purchase:view')")
    public R<List<ProcurementDtos.RequestView>> requests(@RequestParam(required = false) String status) {
        return R.ok(requestService.list(tenant(), status));
    }

    @GetMapping("/requests/{id}")
    @PreAuthorize("hasAuthority('purchase:view')")
    public R<ProcurementDtos.RequestView> request(@PathVariable Long id) {
        return R.ok(requestService.get(tenant(), id));
    }

    @PostMapping("/requests/{id}/submit")
    @PreAuthorize("hasAuthority('purchase:request')")
    public R<ProcurementDtos.RequestView> submitRequest(@PathVariable Long id) {
        return R.ok(requestService.submit(tenant(), id));
    }

    @PostMapping("/requests/{id}/approve")
    @PreAuthorize("hasAuthority('purchase:approve')")
    public R<ProcurementDtos.RequestView> approveRequest(@PathVariable Long id,
                                                        @Valid @RequestBody ProcurementDtos.DecisionRequest body) {
        return R.ok(requestService.approve(tenant(), id, body));
    }

    @PostMapping("/requests/{id}/reject")
    @PreAuthorize("hasAuthority('purchase:approve')")
    public R<ProcurementDtos.RequestView> rejectRequest(@PathVariable Long id,
                                                        @Valid @RequestBody ProcurementDtos.DecisionRequest body) {
        return R.ok(requestService.reject(tenant(), id, body));
    }

    @PostMapping("/requests/{id}/convert")
    @PreAuthorize("hasAuthority('purchase:order')")
    public R<ProcurementDtos.OrderView> convert(@PathVariable Long id,
                                                @Valid @RequestBody ProcurementDtos.ConvertRequest body) {
        return R.ok(orderService.createFromRequest(tenant(), id, body));
    }

    // ---------------------------- 采购订单 ----------------------------
    @GetMapping("/orders")
    @PreAuthorize("hasAuthority('purchase:view')")
    public R<List<ProcurementDtos.OrderView>> orders(@RequestParam(required = false) Long supplierId,
                                                     @RequestParam(required = false) String status) {
        return R.ok(orderService.listBySupplier(tenant(), supplierId, status));
    }

    @GetMapping("/orders/{id}")
    @PreAuthorize("hasAuthority('purchase:view')")
    public R<ProcurementDtos.OrderView> order(@PathVariable Long id) {
        return R.ok(orderService.get(tenant(), id));
    }

    @PostMapping("/orders/{id}/submit")
    @PreAuthorize("hasAuthority('purchase:order')")
    public R<ProcurementDtos.OrderView> submitOrder(@PathVariable Long id) {
        return R.ok(orderService.submit(tenant(), id));
    }

    @PostMapping("/orders/{id}/confirm")
    @PreAuthorize("hasAuthority('purchase:order')")
    public R<ProcurementDtos.OrderView> confirmOrder(@PathVariable Long id) {
        return R.ok(orderService.confirm(tenant(), id));
    }

    @PostMapping("/orders/{id}/cancel")
    @PreAuthorize("hasAuthority('purchase:order')")
    public R<ProcurementDtos.OrderView> cancelOrder(@PathVariable Long id,
                                                    @Valid @RequestBody ProcurementDtos.CancelRequest body) {
        return R.ok(orderService.cancel(tenant(), id, body));
    }

    @PostMapping("/orders/{id}/receive")
    @PreAuthorize("hasAuthority('purchase:receive')")
    public R<ProcurementDtos.OrderView> receive(@PathVariable Long id,
                                                @Valid @RequestBody ProcurementDtos.ReceiveRequest body) {
        return R.ok(orderService.receive(tenant(), id, body));
    }

    @PostMapping("/orders/{id}/close")
    @PreAuthorize("hasAuthority('purchase:order')")
    public R<ProcurementDtos.OrderView> closeOrder(@PathVariable Long id) {
        return R.ok(orderService.close(tenant(), id));
    }

    private static Long tenant() {
        Long t = TenantContext.get();
        if (t == null) throw new ProcurementException(ProcurementErrorCode.PARAM_INVALID, "缺少租户上下文");
        return t;
    }
}
