package com.lumen.quotation.controller;

import com.lumen.common.api.R;
import com.lumen.common.tenant.TenantContext;
import com.lumen.quotation.QuotationErrorCode;
import com.lumen.quotation.QuotationException;
import com.lumen.quotation.dto.InquiryDtos;
import com.lumen.quotation.service.InquiryService;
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
import java.util.Map;

/** 管理端询价接口. */
@RestController
@RequestMapping("/api/v1/inquiries")
@RequiredArgsConstructor
public class InquiryController {
    private final InquiryService service;

    @PostMapping
    @PreAuthorize("hasAuthority('inquiry:create')")
    public R<InquiryDtos.View> create(@Valid @RequestBody InquiryDtos.CreateRequest body) {
        return R.ok(service.create(tenant(), body));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('inquiry:view')")
    public R<InquiryDtos.View> get(@PathVariable Long id) {
        return R.ok(service.get(tenant(), id));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('inquiry:view')")
    public R<List<InquiryDtos.View>> list(@RequestParam(name = "status", required = false) String status,
                                          @RequestParam(name = "customerId", required = false) Long customerId) {
        return R.ok(service.list(tenant(), status, customerId));
    }

    @PostMapping("/{id}/assign")
    @PreAuthorize("hasAuthority('inquiry:assign')")
    public R<Void> assign(@PathVariable Long id, @RequestBody(required = false) Map<String, Object> body) {
        service.assign(tenant(), id, body == null ? null : longOf(body.get("salesId")));
        return R.ok(null);
    }

    @PostMapping("/{id}/accept")
    @PreAuthorize("hasAuthority('inquiry:accept')")
    public R<Void> accept(@PathVariable Long id) {
        service.accept(tenant(), id);
        return R.ok(null);
    }

    @PostMapping("/{id}/forward")
    @PreAuthorize("hasAuthority('inquiry:forward')")
    public R<Void> forward(@PathVariable Long id) {
        service.forward(tenant(), id, "order_supervisor");
        return R.ok(null);
    }

    @PostMapping("/{id}/withdraw")
    @PreAuthorize("hasAuthority('inquiry:withdraw')")
    public R<Void> withdraw(@PathVariable Long id) {
        service.withdraw(tenant(), id);
        return R.ok(null);
    }

    private static Long tenant() {
        Long t = TenantContext.get();
        if (t == null) throw new QuotationException(QuotationErrorCode.PARAM_INVALID, "缺少租户上下文");
        return t;
    }

    private static Long longOf(Object v) {
        return v == null ? null : Long.valueOf(String.valueOf(v));
    }
}
