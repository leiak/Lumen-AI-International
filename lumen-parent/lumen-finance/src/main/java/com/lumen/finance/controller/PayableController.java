package com.lumen.finance.controller;

import com.lumen.common.api.R;
import com.lumen.common.audit.Audit;
import com.lumen.common.security.SecurityUtil;
import com.lumen.common.tenant.TenantContext;
import com.lumen.finance.dto.PayableDtos;
import com.lumen.finance.service.PayableService;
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
import java.util.Map;

/**
 * 供应商应付单 REST 控制器 (Iteration 4.43).
 *
 * <p>路径 {@code /api/v1/finance/payables}；5 个端点：
 * <ul>
 *   <li>GET `` / GET ``/{id}`` — {@code finance:payable:view}</li>
 *   <li>POST ``/{id}/approve|pay|cancel`` — {@code finance:payable:manage} + {@code @Audit}</li>
 * </ul>
 * 应付单由采购收货经 {@code PayablePort} 适配器自动生成（无手工创建端点）。
 */
@RestController
@RequestMapping("/api/v1/finance/payables")
@RequiredArgsConstructor
public class PayableController {

    private final PayableService payableService;

    @GetMapping
    @PreAuthorize("hasAuthority('finance:payable:view')")
    public R<List<PayableDtos.View>> list(@RequestParam(required = false) String status,
                                          @RequestParam(required = false) Long supplierId) {
        return R.ok(payableService.list(TenantContext.require(), status, supplierId));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('finance:payable:view')")
    public R<PayableDtos.View> get(@PathVariable Long id) {
        return R.ok(payableService.get(TenantContext.require(), id));
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasAuthority('finance:payable:manage')")
    @Audit(action = "approve", resource = "supplier_payable")
    public R<PayableDtos.View> approve(@PathVariable Long id) {
        return R.ok(payableService.approve(TenantContext.require(), id, SecurityUtil.getCurrentUserId()));
    }

    @PostMapping("/{id}/pay")
    @PreAuthorize("hasAuthority('finance:payable:manage')")
    @Audit(action = "pay", resource = "supplier_payable")
    public R<PayableDtos.View> pay(@PathVariable Long id) {
        return R.ok(payableService.pay(TenantContext.require(), id, SecurityUtil.getCurrentUserId()));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('finance:payable:manage')")
    @Audit(action = "cancel", resource = "supplier_payable")
    public R<PayableDtos.View> cancel(@PathVariable Long id,
                                      @RequestBody(required = false) Map<String, Object> body) {
        Object raw = body == null ? null : body.get("reason");
        String reason = raw == null ? null : String.valueOf(raw);
        return R.ok(payableService.cancel(TenantContext.require(), id, reason, SecurityUtil.getCurrentUserId()));
    }
}
