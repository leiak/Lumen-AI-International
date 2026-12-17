package com.lumen.quotation.controller;

import com.lumen.common.api.R;
import com.lumen.common.tenant.TenantContext;
import com.lumen.quotation.QuotationErrorCode;
import com.lumen.quotation.QuotationException;
import com.lumen.quotation.dto.QuotationDtos;
import com.lumen.quotation.service.QuotationExportService;
import com.lumen.quotation.service.QuotationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/** 管理端报价接口. */
@RestController
@RequestMapping("/api/v1/quotations")
@RequiredArgsConstructor
public class QuotationController {
    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private static final DateTimeFormatter FILE_TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final QuotationService service;
    private final QuotationExportService exportService;

    @PostMapping
    @PreAuthorize("hasAuthority('quotation:create')")
    public R<QuotationDtos.View> create(@Valid @RequestBody QuotationDtos.CreateDraftRequest body) {
        return R.ok(service.createDraft(tenant(), null, body));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('quotation:view')")
    public R<QuotationDtos.View> get(@PathVariable Long id) {
        return R.ok(service.get(tenant(), id));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('quotation:view')")
    public R<List<QuotationDtos.View>> list(@RequestParam(name = "status", required = false) String status,
                                            @RequestParam(name = "customerId", required = false) Long customerId) {
        return R.ok(service.list(tenant(), status, customerId));
    }

    /** 导出当前筛选结果为 xlsx / pdf（4.30）。字面量段 `/export` 优先于 `/{id}`。 */
    @GetMapping("/export")
    @PreAuthorize("hasAuthority('quotation:view')")
    public ResponseEntity<byte[]> export(
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "customerId", required = false) Long customerId,
            @RequestParam(name = "format", defaultValue = "xlsx") String format) {
        byte[] body = exportService.export(tenant(), status, customerId, format);
        String ext = "pdf".equalsIgnoreCase(format == null ? "" : format.trim()) ? "pdf" : "xlsx";
        String filename = "报价单_" + LocalDateTime.now().format(FILE_TS) + "." + ext;
        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(filename, StandardCharsets.UTF_8).build());
        headers.setContentType("pdf".equals(ext) ? MediaType.APPLICATION_PDF : XLSX);
        headers.setContentLength(body.length);
        return new ResponseEntity<>(body, headers, HttpStatus.OK);
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("hasAuthority('quotation:submit')")
    public R<QuotationDtos.View> submit(@PathVariable Long id) {
        return R.ok(service.submit(tenant(), id));
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasAuthority('quotation:approve')")
    public R<QuotationDtos.View> approve(@PathVariable Long id) {
        return R.ok(service.approve(tenant(), id, null, "order_supervisor"));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAuthority('quotation:reject')")
    public R<QuotationDtos.View> reject(@PathVariable Long id,
                                        @RequestBody(required = false) QuotationDtos.RejectRequest body) {
        return R.ok(service.rejectBySupervisor(tenant(), id, null, "order_supervisor", body));
    }

    @PostMapping("/{id}/send")
    @PreAuthorize("hasAuthority('quotation:send')")
    public R<QuotationDtos.View> send(@PathVariable Long id) {
        return R.ok(service.send(tenant(), id));
    }

    @PostMapping("/{id}/withdraw")
    @PreAuthorize("hasAuthority('quotation:withdraw')")
    public R<QuotationDtos.View> withdraw(@PathVariable Long id) {
        return R.ok(service.withdraw(tenant(), id));
    }

    /** 试算不落库：由调用方传入已装载的价目行. */
    @PostMapping("/compute")
    @PreAuthorize("hasAuthority('inquiry:compute')")
    public R<?> compute(@RequestBody(required = false) Map<String, Object> body) {
        if (body == null || body.get("inquiryId") == null) {
            throw new QuotationException(QuotationErrorCode.PARAM_INVALID, "inquiryId 必填");
        }
        Long inquiryId = Long.valueOf(String.valueOf(body.get("inquiryId")));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> raw = (List<Map<String, Object>>) body.get("feeRules");
        List<QuotationDtos.FeeRuleRequest> rules = raw == null ? List.of() : raw.stream()
            .map(m -> new QuotationDtos.FeeRuleRequest(
                str(m.get("feeType")), str(m.get("feeName")), str(m.get("feeCategory")),
                str(m.get("calcBasis")), decimal(m.get("unitPrice")), decimal(m.get("costUnitPrice")),
                str(m.get("currencyCode")), str(m.get("rateSource")),
                m.get("validFrom") == null ? null : java.time.LocalDate.parse(str(m.get("validFrom"))),
                m.get("supplierId") == null ? null : Long.valueOf(str(m.get("supplierId")))))
            .toList();
        return R.ok(service.compute(tenant(), inquiryId, rules));
    }

    private static String str(Object v) { return v == null ? null : String.valueOf(v); }

    private static java.math.BigDecimal decimal(Object v) {
        return v == null ? null : new java.math.BigDecimal(String.valueOf(v));
    }

    private static Long tenant() {
        Long t = TenantContext.get();
        if (t == null) throw new QuotationException(QuotationErrorCode.PARAM_INVALID, "缺少租户上下文");
        return t;
    }
}
