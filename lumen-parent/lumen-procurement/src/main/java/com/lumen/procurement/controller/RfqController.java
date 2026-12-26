package com.lumen.procurement.controller;

import com.lumen.common.api.R;
import com.lumen.common.audit.Audit;
import com.lumen.common.security.SecurityUtil;
import com.lumen.common.tenant.TenantContext;
import com.lumen.procurement.dto.RfqDtos;
import com.lumen.procurement.service.RfqService;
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

/** 4.52 采购询比价与多轮报价端点. */
@RestController
@RequestMapping("/api/v1/procurement/rfqs")
@RequiredArgsConstructor
public class RfqController {

    private final RfqService service;

    @GetMapping("")
    @PreAuthorize("hasAuthority('purchase:rfq:view')")
    public R<List<RfqDtos.View>> list(@RequestParam(required = false) String status) {
        return R.ok(service.list(TenantContext.require(), status));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('purchase:rfq:view')")
    public R<RfqDtos.View> get(@PathVariable Long id) {
        return R.ok(service.get(TenantContext.require(), id));
    }

    @GetMapping("/{id}/quotes")
    @PreAuthorize("hasAuthority('purchase:rfq:view')")
    public R<List<RfqDtos.QuoteView>> quotes(@PathVariable Long id,
                                             @RequestParam(required = false) Integer roundNo,
                                             @RequestParam(required = false) Long supplierId) {
        return R.ok(service.quotes(TenantContext.require(), id, roundNo, supplierId));
    }

    @GetMapping("/{id}/compare")
    @PreAuthorize("hasAuthority('purchase:rfq:view')")
    public R<RfqDtos.CompareView> compare(@PathVariable Long id,
                                          @RequestParam(required = false) Integer roundNo) {
        return R.ok(service.compare(TenantContext.require(), id, roundNo));
    }

    @PostMapping("")
    @PreAuthorize("hasAuthority('purchase:rfq:manage')")
    @Audit(action = "rfqCreate", resource = "rfq")
    public R<RfqDtos.View> create(@Valid @RequestBody RfqDtos.CreateRequest body) {
        return R.ok(service.create(TenantContext.require(), body, SecurityUtil.getCurrentUserId()));
    }

    @PostMapping("/{id}/open")
    @PreAuthorize("hasAuthority('purchase:rfq:manage')")
    @Audit(action = "rfqOpen", resource = "rfq")
    public R<RfqDtos.View> open(@PathVariable Long id) {
        return R.ok(service.open(TenantContext.require(), id, SecurityUtil.getCurrentUserId()));
    }

    @PostMapping("/{id}/quotes")
    @PreAuthorize("hasAuthority('purchase:rfq:manage')")
    @Audit(action = "rfqQuoteSubmit", resource = "rfq")
    public R<RfqDtos.QuoteView> submitQuote(@PathVariable Long id,
                                            @Valid @RequestBody RfqDtos.SubmitQuoteRequest body) {
        return R.ok(service.submitQuote(TenantContext.require(), id, body,
                SecurityUtil.getCurrentUserId()));
    }

    @PostMapping("/{id}/quotes/{quoteId}/withdraw")
    @PreAuthorize("hasAuthority('purchase:rfq:manage')")
    @Audit(action = "rfqQuoteWithdraw", resource = "rfq")
    public R<RfqDtos.QuoteView> withdrawQuote(@PathVariable Long id, @PathVariable Long quoteId) {
        return R.ok(service.withdrawQuote(TenantContext.require(), id, quoteId,
                SecurityUtil.getCurrentUserId()));
    }

    @PostMapping("/{id}/close-round")
    @PreAuthorize("hasAuthority('purchase:rfq:manage')")
    @Audit(action = "rfqCloseRound", resource = "rfq")
    public R<RfqDtos.View> closeRound(@PathVariable Long id) {
        return R.ok(service.closeRound(TenantContext.require(), id, SecurityUtil.getCurrentUserId()));
    }

    @PostMapping("/{id}/next-round")
    @PreAuthorize("hasAuthority('purchase:rfq:manage')")
    @Audit(action = "rfqNextRound", resource = "rfq")
    public R<RfqDtos.View> nextRound(@PathVariable Long id) {
        return R.ok(service.nextRound(TenantContext.require(), id, SecurityUtil.getCurrentUserId()));
    }

    @PostMapping("/{id}/award")
    @PreAuthorize("hasAuthority('purchase:rfq:manage')")
    @Audit(action = "rfqAward", resource = "rfq")
    public R<RfqDtos.View> award(@PathVariable Long id, @Valid @RequestBody RfqDtos.AwardRequest body) {
        return R.ok(service.award(TenantContext.require(), id, body, SecurityUtil.getCurrentUserId()));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('purchase:rfq:manage')")
    @Audit(action = "rfqCancel", resource = "rfq")
    public R<RfqDtos.View> cancel(@PathVariable Long id,
                                  @RequestBody(required = false) RfqDtos.CancelRequest body) {
        return R.ok(service.cancel(TenantContext.require(), id, body == null ? null : body.reason(),
                SecurityUtil.getCurrentUserId()));
    }

    @PostMapping("/{id}/convert-to-po")
    @PreAuthorize("hasAuthority('purchase:rfq:manage')")
    @Audit(action = "rfqConvertToPo", resource = "rfq")
    public R<RfqDtos.View> convertToPo(@PathVariable Long id) {
        return R.ok(service.convertToPo(TenantContext.require(), id, SecurityUtil.getCurrentUserId()));
    }
}
