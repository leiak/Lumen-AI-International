package com.lumen.procurement.controller;

import com.lumen.common.api.R;
import com.lumen.common.tenant.TenantContext;
import com.lumen.procurement.dto.SupplierPortalDtos;
import com.lumen.procurement.security.SupplierContext;
import com.lumen.procurement.security.SupplierPortalAuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 4.48 供应商门户认证端点 /api/auth/supplier. */
@RestController
@RequestMapping("/api/auth/supplier")
@RequiredArgsConstructor
public class SupplierAuthController {

    private final SupplierPortalAuthService authService;

    /** 4.48 认证入口无 Bearer，TenantContext 由多租户拦截器缺省为 0；显式钉到默认租户 1。 */
    @ModelAttribute
    public void ensureDefaultTenant() {
        if (TenantContext.get() == null || TenantContext.get() == 0L) {
            TenantContext.set(1L);
        }
    }

    @PostMapping("/login")
    public R<SupplierPortalDtos.LoginResponse> login(@Valid @RequestBody SupplierPortalDtos.LoginRequest req) {
        return R.ok(authService.login(req));
    }

    @PostMapping("/select-supplier")
    public R<SupplierPortalDtos.LoginResponse> selectSupplier(
            @RequestBody SupplierPortalDtos.SelectSupplierRequest req) {
        return R.ok(authService.selectSupplier(req.userId(), req.supplierId()));
    }

    @PostMapping("/refresh")
    public R<Map<String, String>> refresh(@RequestHeader("X-Refresh-Token") String refreshToken) {
        return R.ok(authService.refresh(refreshToken));
    }

    @GetMapping("/me")
    public R<SupplierPortalDtos.MeResponse> me() {
        return R.ok(authService.me(SupplierContext.requireUserId(), SupplierContext.requireSupplierId()));
    }
}
