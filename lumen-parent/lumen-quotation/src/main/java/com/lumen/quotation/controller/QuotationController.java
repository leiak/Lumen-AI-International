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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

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

    /** 4.62 试算不落库：币种/折扣缺省 + 可选覆盖价目行，返回契约化结果. */
    @PostMapping("/compute")
    @PreAuthorize("hasAuthority('inquiry:compute')")
    public R<QuotationDtos.ComputeView> compute(@RequestBody(required = false) QuotationDtos.ComputeRequest body) {
        if (body == null || body.inquiryId() == null) {
            throw new QuotationException(QuotationErrorCode.PARAM_INVALID, "inquiryId 必填");
        }
        return R.ok(service.compute(tenant(), body));
    }

    /** 4.62 费用行手工编辑（仅 DRAFT / APPROVAL_REJECTED）. */
    @PutMapping("/{id}/items")
    @PreAuthorize("hasAuthority('quotation:create')")
    public R<QuotationDtos.View> updateItems(@PathVariable Long id,
                                            @Valid @RequestBody QuotationDtos.UpdateItemsRequest body) {
        return R.ok(service.updateItems(tenant(), id, body));
    }

    private static Long tenant() {
        Long t = TenantContext.get();
        if (t == null) throw new QuotationException(QuotationErrorCode.PARAM_INVALID, "缺少租户上下文");
        return t;
    }
}
