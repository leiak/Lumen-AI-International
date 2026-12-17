package com.lumen.tracking.controller;

import com.lumen.common.api.R;
import com.lumen.common.tenant.TenantContext;
import com.lumen.tracking.TrackingErrorCode;
import com.lumen.tracking.TrackingException;
import com.lumen.tracking.dto.TrackingDtos;
import com.lumen.tracking.service.TrackingExportService;
import com.lumen.tracking.service.TrackingIngestService;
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

/** 管理端跟踪事件接口. */
@RestController
@RequestMapping("/api/v1/tracking")
@RequiredArgsConstructor
public class TrackingController {
    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private static final DateTimeFormatter FILE_TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final TrackingIngestService service;
    private final TrackingExportService exportService;

    @PostMapping("/events")
    @PreAuthorize("hasAuthority('tracking:ingest')")
    public R<TrackingDtos.EventView> ingest(@Valid @RequestBody TrackingDtos.IngestRequest body) {
        return R.ok(service.ingest(tenant(), body));
    }

    @GetMapping("/events")
    @PreAuthorize("hasAuthority('tracking:view')")
    public R<List<TrackingDtos.EventView>> list(@RequestParam(required = false) Long orderId,
                                                @RequestParam(required = false) String pipelineStatus) {
        return R.ok(service.list(tenant(), orderId, pipelineStatus));
    }

    /** 导出跟踪事件当前筛选结果为 xlsx / pdf（4.34）。字面量段 `/events/export` 优先于 `/events/{id}`。 */
    @GetMapping("/events/export")
    @PreAuthorize("hasAuthority('tracking:view')")
    public ResponseEntity<byte[]> export(
            @RequestParam(required = false) Long orderId,
            @RequestParam(required = false) String pipelineStatus,
            @RequestParam(required = false, defaultValue = "xlsx") String format) {
        byte[] body = exportService.exportEvents(tenant(), orderId, pipelineStatus, format);
        String ext = "pdf".equalsIgnoreCase(format == null ? "" : format.trim()) ? "pdf" : "xlsx";
        String filename = "跟踪事件_" + LocalDateTime.now().format(FILE_TS) + "." + ext;
        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(filename, StandardCharsets.UTF_8).build());
        headers.setContentType("pdf".equals(ext) ? MediaType.APPLICATION_PDF : XLSX);
        headers.setContentLength(body.length);
        return new ResponseEntity<>(body, headers, HttpStatus.OK);
    }

    @GetMapping("/events/{id}")
    @PreAuthorize("hasAuthority('tracking:view')")
    public R<TrackingDtos.EventView> get(@PathVariable Long id) {
        return R.ok(service.get(tenant(), id));
    }

    @GetMapping("/orders/{orderId}/timeline")
    @PreAuthorize("hasAuthority('tracking:view')")
    public R<List<TrackingDtos.EventView>> timeline(@PathVariable Long orderId) {
        return R.ok(service.timeline(tenant(), orderId));
    }

    static Long tenant() {
        Long t = TenantContext.get();
        if (t == null) throw new TrackingException(TrackingErrorCode.PARAM_INVALID, "缺少租户上下文");
        return t;
    }
}
