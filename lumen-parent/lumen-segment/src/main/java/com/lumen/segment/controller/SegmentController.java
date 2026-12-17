package com.lumen.segment.controller;

import com.lumen.common.api.R;
import com.lumen.common.tenant.TenantContext;
import com.lumen.segment.SegmentErrorCode;
import com.lumen.segment.SegmentException;
import com.lumen.segment.dto.SegmentDtos;
import com.lumen.segment.service.HandoverService;
import com.lumen.segment.service.ResponsibilityTraceService;
import com.lumen.segment.service.SegmentMergeService;
import com.lumen.segment.service.SegmentExportService;
import com.lumen.segment.service.SegmentService;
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

/** 管理端多式联运段接口. */
@RestController
@RequestMapping("/api/v1/segments")
@RequiredArgsConstructor
public class SegmentController {
    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private static final DateTimeFormatter FILE_TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final SegmentService segmentService;
    private final HandoverService handoverService;
    private final SegmentMergeService mergeService;
    private final ResponsibilityTraceService traceService;
    private final SegmentExportService exportService;

    @PostMapping
    @PreAuthorize("hasAuthority('segment:create')")
    public R<SegmentDtos.View> create(@Valid @RequestBody SegmentDtos.CreateRequest body) {
        return R.ok(segmentService.create(tenant(), body));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('segment:view')")
    public R<SegmentDtos.View> get(@PathVariable Long id) {
        return R.ok(segmentService.get(tenant(), id));
    }

    @GetMapping("/orders/{orderId}")
    @PreAuthorize("hasAuthority('segment:view')")
    public R<List<SegmentDtos.View>> byOrder(@PathVariable Long orderId) {
        return R.ok(segmentService.listByOrder(tenant(), orderId));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('segment:view')")
    public R<List<SegmentDtos.View>> list(
            @org.springframework.web.bind.annotation.RequestParam(required = false) String status,
            @org.springframework.web.bind.annotation.RequestParam(required = false) Long orderId,
            @org.springframework.web.bind.annotation.RequestParam(required = false) String mode) {
        return R.ok(segmentService.list(tenant(), status, orderId, mode));
    }

    /**
     * 导出当前筛选结果为 xlsx / pdf（4.32）。
     *
     * <p><b>路径顺序</b>：{@code /export} 是字面量段，Spring MVC 优先于 {@code /{id}} 模板段。
     */
    @GetMapping("/export")
    @PreAuthorize("hasAuthority('segment:view')")
    public ResponseEntity<byte[]> export(
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "orderId", required = false) Long orderId,
            @RequestParam(name = "mode", required = false) String mode,
            @RequestParam(name = "format", defaultValue = "xlsx") String format) {
        byte[] body = exportService.export(tenant(), status, orderId, mode, format);
        String ext = "pdf".equalsIgnoreCase(format == null ? "" : format.trim()) ? "pdf" : "xlsx";
        String filename = "运输段_" + LocalDateTime.now().format(FILE_TS) + "." + ext;
        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(filename, StandardCharsets.UTF_8).build());
        headers.setContentType("pdf".equals(ext) ? MediaType.APPLICATION_PDF : XLSX);
        headers.setContentLength(body.length);
        return new ResponseEntity<>(body, headers, HttpStatus.OK);
    }

    @PostMapping("/{id}/advance")
    @PreAuthorize("hasAuthority('segment:advance')")
    public R<SegmentDtos.View> advance(@PathVariable Long id,
                                       @RequestBody SegmentDtos.AdvanceRequest body) {
        return R.ok(segmentService.advance(tenant(), id, body));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('segment:cancel')")
    public R<SegmentDtos.View> cancel(@PathVariable Long id,
                                      @RequestBody(required = false) Map<String, Object> body) {
        return R.ok(segmentService.cancel(tenant(), id, str(body, "reason")));
    }

    @PostMapping("/handovers")
    @PreAuthorize("hasAuthority('segment:handover')")
    public R<SegmentDtos.HandoverView> handover(@Valid @RequestBody SegmentDtos.HandoverRequest body) {
        return R.ok(handoverService.record(tenant(), body));
    }

    @GetMapping("/handovers/orders/{orderId}")
    @PreAuthorize("hasAuthority('segment:view')")
    public R<List<SegmentDtos.HandoverView>> handoversByOrder(@PathVariable Long orderId) {
        return R.ok(handoverService.listByOrder(tenant(), orderId));
    }

    @GetMapping("/orders/{orderId}/overall")
    @PreAuthorize("hasAuthority('segment:view')")
    public R<SegmentDtos.OverallView> overall(@PathVariable Long orderId) {
        return R.ok(mergeService.merge(tenant(), orderId));
    }

    @GetMapping("/handovers/{id}/trace")
    @PreAuthorize("hasAuthority('segment:view')")
    public R<SegmentDtos.TraceView> trace(@PathVariable Long id) {
        return R.ok(traceService.trace(tenant(), id));
    }

    private static Long tenant() {
        Long t = TenantContext.get();
        if (t == null) throw new SegmentException(SegmentErrorCode.PARAM_INVALID, "缺少租户上下文");
        return t;
    }

    private static String str(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) return null;
        return String.valueOf(body.get(key));
    }
}
