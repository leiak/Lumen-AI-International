package com.lumen.customs.controller;

import com.lumen.common.api.R;
import com.lumen.common.audit.Audit;
import com.lumen.common.tenant.TenantContext;
import com.lumen.customs.CustomsErrorCode;
import com.lumen.customs.CustomsException;
import com.lumen.customs.dto.CustomsDtos;
import com.lumen.customs.service.CustomsDeclarationService;
import com.lumen.customs.service.CustomsExportService;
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

/** 管理端报关接口. */
@RestController
@RequestMapping("/api/v1/customs/declarations")
@RequiredArgsConstructor
public class CustomsController {
    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private static final DateTimeFormatter FILE_TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final CustomsDeclarationService service;
    private final CustomsExportService exportService;

    @PostMapping
    @PreAuthorize("hasAuthority('customs:create')")
    public R<CustomsDtos.View> create(@Valid @RequestBody CustomsDtos.CreateRequest body) {
        return R.ok(service.create(tenant(), body));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('customs:view')")
    public R<List<CustomsDtos.View>> list(@RequestParam(required = false) String status,
                                          @RequestParam(required = false) Long orderId) {
        return R.ok(service.list(tenant(), status, orderId));
    }

    /**
     * 导出当前筛选结果为 xlsx / pdf（4.28）。
     *
     * <p><b>路径顺序</b>：{@code /export} 是字面量段，Spring MVC 的模式比较器优先于
     * {@code /{id}} 模板段，所以不会被 get(Long) 抢走——与 {@code PortalInvoiceController}
     * 的 {@code /export} 同理。这条保证与声明顺序无关，但**别把它改成动态段**。
     */
    @GetMapping("/export")
    @PreAuthorize("hasAuthority('customs:view')")
    public ResponseEntity<byte[]> export(@RequestParam(required = false) String status,
                                          @RequestParam(required = false) Long orderId,
                                          @RequestParam(required = false, defaultValue = "xlsx") String format) {
        byte[] body = exportService.export(tenant(), status, orderId, format);
        String ext = "pdf".equalsIgnoreCase(format == null ? "" : format.trim()) ? "pdf" : "xlsx";
        String filename = "报关单_" + LocalDateTime.now().format(FILE_TS) + "." + ext;
        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(filename, StandardCharsets.UTF_8).build());
        headers.setContentType("pdf".equals(ext) ? MediaType.APPLICATION_PDF : XLSX);
        headers.setContentLength(body.length);
        return new ResponseEntity<>(body, headers, HttpStatus.OK);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('customs:view')")
    public R<CustomsDtos.View> get(@PathVariable Long id) {
        return R.ok(service.get(tenant(), id));
    }

    @GetMapping("/orders/{orderId}")
    @PreAuthorize("hasAuthority('customs:view')")
    public R<List<CustomsDtos.View>> byOrder(@PathVariable Long orderId) {
        return R.ok(service.listByOrder(tenant(), orderId));
    }

    @PostMapping("/{id}/pre-submit")
    @PreAuthorize("hasAuthority('customs:submit')")
    public R<CustomsDtos.View> preSubmit(@PathVariable Long id) {
        return R.ok(service.preSubmit(tenant(), id));
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("hasAuthority('customs:submit')")
    public R<CustomsDtos.View> submit(@PathVariable Long id) {
        return R.ok(service.submit(tenant(), id));
    }

    @PostMapping("/{id}/inspect")
    @PreAuthorize("hasAuthority('customs:inspect')")
    public R<CustomsDtos.View> inspect(@PathVariable Long id,
                                       @RequestBody(required = false) Map<String, Object> body) {
        return R.ok(service.inspect(tenant(), id, str(body, "result")));
    }

    @PostMapping("/{id}/release")
    @PreAuthorize("hasAuthority('customs:release')")
    public R<CustomsDtos.View> release(@PathVariable Long id) {
        return R.ok(service.release(tenant(), id));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAuthority('customs:reject')")
    public R<CustomsDtos.View> reject(@PathVariable Long id,
                                      @RequestBody(required = false) Map<String, Object> body) {
        return R.ok(service.reject(tenant(), id, str(body, "reason")));
    }

    @PostMapping("/{id}/close")
    @PreAuthorize("hasAuthority('customs:close')")
    public R<CustomsDtos.View> close(@PathVariable Long id) {
        return R.ok(service.close(tenant(), id));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('customs:cancel')")
    public R<CustomsDtos.View> cancel(@PathVariable Long id,
                                      @RequestBody(required = false) Map<String, Object> body) {
        return R.ok(service.cancel(tenant(), id, str(body, "reason")));
    }

    @PostMapping("/{id}/void")
    @PreAuthorize("hasAuthority('customs:void')")
    public R<CustomsDtos.View> voided(@PathVariable Long id,
                                      @RequestBody(required = false) Map<String, Object> body) {
        return R.ok(service.voided(tenant(), id, str(body, "reason")));
    }

    @PostMapping("/{id}/return")
    @PreAuthorize("hasAuthority('customs:create')")
    public R<CustomsDtos.View> returnToDraft(@PathVariable Long id,
                                             @RequestBody(required = false) Map<String, Object> body) {
        return R.ok(service.returnToDraft(tenant(), id, str(body, "reason")));
    }

    /** 4.41：RETURNED → DRAFT「重新编辑」，与 /return 语义分离，复用 customs:create. */
    @PostMapping("/{id}/redraft")
    @PreAuthorize("hasAuthority('customs:create')")
    @Audit(action = "redraft", resource = "customs_declaration")
    public R<CustomsDtos.View> redraft(@PathVariable Long id,
                                       @RequestBody(required = false) Map<String, Object> body) {
        return R.ok(service.redraft(tenant(), id, str(body, "reason")));
    }

    /** 4.41：INSPECTING → INSPECTION_EXCEPTION 查验异常登记，复用 customs:inspect. */
    @PostMapping("/{id}/inspect-exception")
    @PreAuthorize("hasAuthority('customs:inspect')")
    @Audit(action = "inspect_exception", resource = "customs_declaration")
    public R<CustomsDtos.View> inspectException(@PathVariable Long id,
                                                 @RequestBody(required = false) Map<String, Object> body) {
        return R.ok(service.inspectException(tenant(), id, str(body, "reason")));
    }

    static Long tenant() {
        Long t = TenantContext.get();
        if (t == null) throw new CustomsException(CustomsErrorCode.PARAM_INVALID, "缺少租户上下文");
        return t;
    }

    private static String str(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) return null;
        return String.valueOf(body.get(key));
    }
}
