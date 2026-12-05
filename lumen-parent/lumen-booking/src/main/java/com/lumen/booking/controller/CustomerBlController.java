package com.lumen.booking.controller;

import com.lumen.booking.dto.BlDtos;
import com.lumen.booking.service.BlService;
import com.lumen.common.api.R;
import com.lumen.customer.web.PortalIdentity;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 门户端提单接口：customerId 只从 JWT 取，不读 body/query. */
@RestController
@RequestMapping("/api/customer/bl")
@RequiredArgsConstructor
public class CustomerBlController {
    private final BlService service;

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('customer:bl:view')")
    public R<BlDtos.View> get(@PathVariable Long id) {
        return R.ok(service.getOwned(PortalIdentity.requireTenantId(), id,
                PortalIdentity.requireCounterpartyId()));
    }

    @PostMapping("/{id}/confirm")
    @PreAuthorize("hasAuthority('customer:bl:confirm')")
    public R<BlDtos.View> confirm(@PathVariable Long id) {
        service.getOwned(PortalIdentity.requireTenantId(), id,
                PortalIdentity.requireCounterpartyId());
        return R.ok(service.confirm(PortalIdentity.requireTenantId(), id));
    }

    @PostMapping("/{id}/return")
    @PreAuthorize("hasAuthority('customer:bl:return')")
    public R<BlDtos.View> returnDraft(@PathVariable Long id,
                                      @RequestBody(required = false) Map<String, Object> body) {
        service.getOwned(PortalIdentity.requireTenantId(), id,
                PortalIdentity.requireCounterpartyId());
        String reason = body == null || body.get("reason") == null
                ? null : String.valueOf(body.get("reason"));
        return R.ok(service.returnToDraft(PortalIdentity.requireTenantId(), id, reason));
    }
}
