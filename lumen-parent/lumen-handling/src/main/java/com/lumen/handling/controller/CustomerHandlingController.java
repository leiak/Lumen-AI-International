package com.lumen.handling.controller;

import com.lumen.common.api.R;
import com.lumen.customer.web.PortalIdentity;
import com.lumen.handling.dto.HandlingDtos;
import com.lumen.handling.service.TransshipmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 门户端转运任务查询：customerId 只从 JWT 取，跨客户拒绝. */
@RestController
@RequestMapping("/api/customer/handling")
@RequiredArgsConstructor
public class CustomerHandlingController {
    private final TransshipmentService transshipmentService;

    @GetMapping("/orders/{orderId}")
    @PreAuthorize("hasAuthority('customer:handling:view')")
    public R<List<HandlingDtos.TaskView>> byOrder(@PathVariable Long orderId) {
        return R.ok(transshipmentService.listOwned(PortalIdentity.requireTenantId(),
                orderId, PortalIdentity.requireCounterpartyId()));
    }
}
