package com.lumen.customs.controller;

import com.lumen.common.api.R;
import com.lumen.customer.web.PortalIdentity;
import com.lumen.customs.CustomsErrorCode;
import com.lumen.customs.CustomsException;
import com.lumen.customs.dto.CustomsDtos;
import com.lumen.customs.service.CustomsDeclarationService;
import com.lumen.order.dto.OrderDetailView;
import com.lumen.order.service.OrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 门户端报关单查询：customerId 只从 JWT 取，跨客户一律 CUSTOMER_MISMATCH. */
@RestController
@RequestMapping("/api/customer/customs")
@RequiredArgsConstructor
public class CustomerCustomsController {
    private final CustomsDeclarationService service;
    private final OrderService orderService;

    @GetMapping("/declarations/{id}")
    @PreAuthorize("hasAuthority('customer:customs:view')")
    public R<CustomsDtos.View> get(@PathVariable Long id) {
        Long tenantId = PortalIdentity.requireTenantId();
        Long customerId = PortalIdentity.requireCounterpartyId();
        CustomsDtos.View view = service.get(tenantId, id);
        if (view.orderId() == null) throw new CustomsException(CustomsErrorCode.CUSTOMER_MISMATCH);
        OrderDetailView order = orderService.get(view.orderId());
        if (order == null || !customerId.equals(order.customerId())) {
            throw new CustomsException(CustomsErrorCode.CUSTOMER_MISMATCH);
        }
        return R.ok(view);
    }
}
