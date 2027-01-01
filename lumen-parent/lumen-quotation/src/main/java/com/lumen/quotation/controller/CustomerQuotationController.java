package com.lumen.quotation.controller;

import com.lumen.common.api.R;
import com.lumen.customer.web.PortalIdentity;
import com.lumen.quotation.dto.InquiryDtos;
import com.lumen.quotation.dto.QuotationDtos;
import com.lumen.quotation.service.InquiryService;
import com.lumen.quotation.service.QuotationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 门户端询价/报价接口.
 *
 * <p>customerId 只从 {@link PortalIdentity#requireCounterpartyId()} 取，绝不从 body/query 读；
 * 跨客户访问一律 403/404，不泄露存在性。
 */
@RestController
@RequestMapping("/api/customer")
@RequiredArgsConstructor
public class CustomerQuotationController {
    private final InquiryService inquiryService;
    private final QuotationService quotationService;

    @PostMapping("/inquiries")
    @PreAuthorize("hasAuthority('customer:inquiry:create')")
    public R<InquiryDtos.View> createInquiry(@Valid @RequestBody InquiryDtos.CreateRequest body) {
        return R.ok(inquiryService.create(PortalIdentity.requireTenantId(), body));
    }

    @GetMapping("/inquiries")
    @PreAuthorize("hasAuthority('customer:inquiry:view')")
    public R<java.util.List<InquiryDtos.View>> listInquiries(
            @org.springframework.web.bind.annotation.RequestParam(name = "status", required = false) String status) {
        return R.ok(inquiryService.list(PortalIdentity.requireTenantId(), status,
                PortalIdentity.requireCounterpartyId()));
    }

    @GetMapping("/inquiries/{id}")
    @PreAuthorize("hasAuthority('customer:inquiry:view')")
    public R<InquiryDtos.View> getInquiry(@PathVariable Long id) {
        return R.ok(inquiryService.getOwned(PortalIdentity.requireTenantId(), id,
                PortalIdentity.requireCounterpartyId()));
    }

    @GetMapping("/quotations")
    @PreAuthorize("hasAuthority('customer:quotation:view')")
    public R<java.util.List<QuotationDtos.View>> listQuotations(
            @org.springframework.web.bind.annotation.RequestParam(name = "status", required = false) String status) {
        return R.ok(quotationService.listForCustomer(PortalIdentity.requireTenantId(),
                PortalIdentity.requireCounterpartyId(), status));
    }

    @GetMapping("/quotations/{id}")
    @PreAuthorize("hasAuthority('customer:quotation:view')")
    public R<QuotationDtos.View> getQuotation(@PathVariable Long id) {
        Long tenant = PortalIdentity.requireTenantId();
        return R.ok(quotationService.getVisibleOwned(tenant, id, PortalIdentity.requireCounterpartyId()));
    }

    @PostMapping("/quotations/{id}/view")
    @PreAuthorize("hasAuthority('customer:quotation:mark-view')")
    public R<QuotationDtos.View> markViewed(@PathVariable Long id) {
        Long tenant = PortalIdentity.requireTenantId();
        return R.ok(quotationService.markViewed(tenant, id, PortalIdentity.requireCounterpartyId()));
    }

    @PostMapping("/quotations/{id}/accept")
    @PreAuthorize("hasAuthority('customer:quotation:accept')")
    public R<QuotationDtos.View> accept(@PathVariable Long id) {
        Long tenant = PortalIdentity.requireTenantId();
        return R.ok(quotationService.accept(tenant, id, PortalIdentity.requireCounterpartyId()));
    }

    @PostMapping("/quotations/{id}/reject")
    @PreAuthorize("hasAuthority('customer:quotation:reject')")
    public R<QuotationDtos.View> reject(@PathVariable Long id,
                                        @RequestBody(required = false) Map<String, Object> body) {
        Long tenant = PortalIdentity.requireTenantId();
        String reason = body == null ? null : String.valueOf(body.getOrDefault("reason", ""));
        return R.ok(quotationService.rejectByCustomer(tenant, id,
            PortalIdentity.requireCounterpartyId(), reason));
    }
}
