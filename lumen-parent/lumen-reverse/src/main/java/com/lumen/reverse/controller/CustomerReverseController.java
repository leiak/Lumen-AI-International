package com.lumen.reverse.controller;

import com.lumen.common.api.R;
import com.lumen.customer.web.PortalIdentity;
import com.lumen.reverse.dto.ReverseDtos;
import com.lumen.reverse.service.ReturnOrderService;
import com.lumen.reverse.service.ReturnRequestService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 门户端退货查询：客户号只从 JWT 取，跨客户一律 CUSTOMER_MISMATCH. */
@RestController
@RequestMapping("/api/customer/reverse")
@RequiredArgsConstructor
public class CustomerReverseController {
    private final ReturnRequestService requestService;
    private final ReturnOrderService orderService;

    @GetMapping("/requests")
    @PreAuthorize("hasAuthority('customer:reverse:view')")
    public R<List<ReverseDtos.RequestView>> myRequests() {
        return R.ok(requestService.listByCustomer(PortalIdentity.requireTenantId(),
                PortalIdentity.requireCounterpartyId()));
    }

    @GetMapping("/requests/{id}")
    @PreAuthorize("hasAuthority('customer:reverse:view')")
    public R<ReverseDtos.RequestView> myRequest(@PathVariable Long id) {
        return R.ok(requestService.getOwned(PortalIdentity.requireTenantId(), id,
                PortalIdentity.requireCounterpartyId()));
    }

    @GetMapping("/orders/{id}")
    @PreAuthorize("hasAuthority('customer:reverse:view')")
    public R<ReverseDtos.OrderView> myOrder(@PathVariable Long id) {
        Long tenantId = PortalIdentity.requireTenantId();
        ReverseDtos.OrderView order = orderService.get(tenantId, id);
        // 先按申请归属校验，再返回逆向单 —— 不能让客户靠猜 orderId 看到别家退货明细
        requestService.getOwned(tenantId, order.requestRef(), PortalIdentity.requireCounterpartyId());
        return R.ok(order);
    }
}
