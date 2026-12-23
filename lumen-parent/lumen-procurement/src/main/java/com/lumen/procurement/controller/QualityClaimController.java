package com.lumen.procurement.controller;

import com.lumen.common.api.R;
import com.lumen.common.audit.Audit;
import com.lumen.common.security.SecurityUtil;
import com.lumen.common.tenant.TenantContext;
import com.lumen.procurement.dto.QualityClaimDtos;
import com.lumen.procurement.service.QualityClaimService;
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

/** 4.50 采购质量扣款与退换索赔端点. */
@RestController
@RequestMapping("/api/v1/procurement/quality-claims")
@RequiredArgsConstructor
public class QualityClaimController {

    private final QualityClaimService service;

    @GetMapping("")
    @PreAuthorize("hasAuthority('purchase:quality_claim:view')")
    public R<List<QualityClaimDtos.View>> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long supplierId) {
        return R.ok(service.list(TenantContext.require(), status, supplierId));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('purchase:quality_claim:view')")
    public R<QualityClaimDtos.View> get(@PathVariable Long id) {
        return R.ok(service.get(TenantContext.require(), id));
    }

    @PostMapping("")
    @PreAuthorize("hasAuthority('purchase:quality_claim:manage')")
    @Audit(action = "qualityClaimCreate", resource = "quality_claim")
    public R<QualityClaimDtos.View> create(@Valid @RequestBody QualityClaimDtos.CreateRequest body) {
        return R.ok(service.create(TenantContext.require(), body.poId(), body.sku(),
                body.penaltyRate(), body.reason(), SecurityUtil.getCurrentUserId()));
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("hasAuthority('purchase:quality_claim:manage')")
    @Audit(action = "qualityClaimSubmit", resource = "quality_claim")
    public R<QualityClaimDtos.View> submit(@PathVariable Long id) {
        return R.ok(service.submit(TenantContext.require(), id, SecurityUtil.getCurrentUserId()));
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasAuthority('purchase:quality_claim:manage')")
    @Audit(action = "qualityClaimApprove", resource = "quality_claim")
    public R<QualityClaimDtos.View> approve(@PathVariable Long id) {
        return R.ok(service.approve(TenantContext.require(), id, SecurityUtil.getCurrentUserId()));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAuthority('purchase:quality_claim:manage')")
    @Audit(action = "qualityClaimReject", resource = "quality_claim")
    public R<QualityClaimDtos.View> reject(@PathVariable Long id,
                                           @RequestBody(required = false) QualityClaimDtos.RejectRequest body) {
        return R.ok(service.reject(TenantContext.require(), id,
                body == null ? null : body.reason(), SecurityUtil.getCurrentUserId()));
    }

    @PostMapping("/{id}/settle")
    @PreAuthorize("hasAuthority('purchase:quality_claim:manage')")
    @Audit(action = "qualityClaimSettle", resource = "quality_claim")
    public R<QualityClaimDtos.View> settle(@PathVariable Long id) {
        return R.ok(service.settle(TenantContext.require(), id, SecurityUtil.getCurrentUserId()));
    }
}
