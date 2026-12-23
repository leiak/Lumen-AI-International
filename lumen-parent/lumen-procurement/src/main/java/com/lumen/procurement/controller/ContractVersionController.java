package com.lumen.procurement.controller;

import com.lumen.common.api.R;
import com.lumen.common.audit.Audit;
import com.lumen.common.security.SecurityUtil;
import com.lumen.common.tenant.TenantContext;
import com.lumen.procurement.dto.ContractVersionDtos;
import com.lumen.procurement.dto.ProcurementDtos;
import com.lumen.procurement.service.ContractVersionService;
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

/** 4.51 采购合同电子签与版本化端点. */
@RestController
@RequestMapping("/api/v1/procurement/contract-versions")
@RequiredArgsConstructor
public class ContractVersionController {

    private final ContractVersionService service;

    @GetMapping("")
    @PreAuthorize("hasAuthority('purchase:contract_version:view')")
    public R<List<ContractVersionDtos.View>> list(
            @RequestParam(required = false) Long contractId,
            @RequestParam(required = false) String status) {
        return R.ok(service.list(TenantContext.require(), contractId, status));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('purchase:contract_version:view')")
    public R<ContractVersionDtos.View> get(@PathVariable Long id) {
        return R.ok(service.get(TenantContext.require(), id));
    }

    @GetMapping("/{id}/signatures")
    @PreAuthorize("hasAuthority('purchase:contract_version:view')")
    public R<List<ContractVersionDtos.SignatureView>> signatures(@PathVariable Long id) {
        return R.ok(service.signatures(TenantContext.require(), id));
    }

    @GetMapping("/{id}/digest")
    @PreAuthorize("hasAuthority('purchase:contract_version:view')")
    public R<ContractVersionDtos.DigestView> digest(@PathVariable Long id) {
        return R.ok(service.digest(TenantContext.require(), id));
    }

    @PostMapping("/init")
    @PreAuthorize("hasAuthority('purchase:contract_version:sign')")
    @Audit(action = "contractVersionInit", resource = "contract_version")
    public R<ContractVersionDtos.View> init(@Valid @RequestBody ProcurementDtos.CreateContractRequest body) {
        return R.ok(service.init(TenantContext.require(), body, SecurityUtil.getCurrentUserId()));
    }

    @PostMapping("/{contractId}/amend")
    @PreAuthorize("hasAuthority('purchase:contract_version:sign')")
    @Audit(action = "contractVersionAmend", resource = "contract_version")
    public R<ContractVersionDtos.View> amend(@PathVariable Long contractId,
                                             @Valid @RequestBody ContractVersionDtos.AmendRequest body) {
        return R.ok(service.amend(TenantContext.require(), contractId, body,
                SecurityUtil.getCurrentUserId()));
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("hasAuthority('purchase:contract_version:sign')")
    @Audit(action = "contractVersionSubmit", resource = "contract_version")
    public R<ContractVersionDtos.View> submit(@PathVariable Long id) {
        return R.ok(service.submit(TenantContext.require(), id, SecurityUtil.getCurrentUserId()));
    }

    @PostMapping("/{id}/sign")
    @PreAuthorize("hasAuthority('purchase:contract_version:sign')")
    @Audit(action = "contractSign", resource = "contract_version")
    public R<ContractVersionDtos.View> sign(@PathVariable Long id,
                                            @Valid @RequestBody ContractVersionDtos.SignRequest body) {
        return R.ok(service.sign(TenantContext.require(), id, body, SecurityUtil.getCurrentUserId()));
    }

    @PostMapping("/{id}/activate")
    @PreAuthorize("hasAuthority('purchase:contract_version:sign')")
    @Audit(action = "contractVersionActivate", resource = "contract_version")
    public R<ContractVersionDtos.View> activate(@PathVariable Long id) {
        return R.ok(service.activate(TenantContext.require(), id, SecurityUtil.getCurrentUserId()));
    }

    @PostMapping("/{id}/void")
    @PreAuthorize("hasAuthority('purchase:contract_version:sign')")
    @Audit(action = "contractVersionVoid", resource = "contract_version")
    public R<ContractVersionDtos.View> voidVersion(@PathVariable Long id) {
        return R.ok(service.voidVersion(TenantContext.require(), id, SecurityUtil.getCurrentUserId()));
    }
}
