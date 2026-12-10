package com.lumen.tracking.controller;

import com.lumen.common.api.R;
import com.lumen.customer.web.PortalIdentity;
import com.lumen.order.dto.OrderDetailView;
import com.lumen.order.service.OrderService;
import com.lumen.tracking.TrackingErrorCode;
import com.lumen.tracking.TrackingException;
import com.lumen.tracking.dto.TrackingDtos;
import com.lumen.tracking.service.TrackingIngestService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 门户端时间线：customerId 只从 JWT 取，跨客户一律 CUSTOMER_MISMATCH. */
@RestController
@RequestMapping("/api/customer/tracking")
@RequiredArgsConstructor
public class CustomerTrackingController {
    private final TrackingIngestService service;
    private final OrderService orderService;

    @GetMapping("/orders/{orderId}/timeline")
    @PreAuthorize("hasAuthority('customer:track:view')")
    public R<List<TrackingDtos.EventView>> timeline(@PathVariable Long orderId) {
        Long tenantId = PortalIdentity.requireTenantId();
        Long customerId = PortalIdentity.requireCounterpartyId();
        OrderDetailView order = orderService.get(orderId);
        if (order == null || !customerId.equals(order.customerId())) {
            throw new TrackingException(TrackingErrorCode.CUSTOMER_MISMATCH);
        }
        return R.ok(service.timeline(tenantId, orderId));
    }
}
