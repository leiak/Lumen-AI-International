package com.lumen.tracking.controller;

import com.lumen.common.api.R;
import com.lumen.tracking.dto.TrackingDtos;
import com.lumen.tracking.service.ExceptionService;
import com.lumen.tracking.service.TrackingExportService;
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

/** 管理端异常事件接口. */
@RestController
@RequestMapping("/api/v1/exceptions")
@RequiredArgsConstructor
public class ExceptionController {
    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private static final DateTimeFormatter FILE_TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final ExceptionService service;
    private final TrackingExportService exportService;

    @PostMapping
    @PreAuthorize("hasAuthority('exception:assign')")
    public R<TrackingDtos.ExceptionView> create(@Valid @RequestBody TrackingDtos.ExceptionCreateRequest body) {
        return R.ok(service.create(TrackingController.tenant(), body));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('exception:view')")
    public R<List<TrackingDtos.ExceptionView>> list(@RequestParam(required = false) String status,
                                                    @RequestParam(required = false) String severity) {
        return R.ok(service.list(TrackingController.tenant(), status, severity));
    }

    /** 导出异常当前筛选结果为 xlsx / pdf（4.34）。字面量段 `/export` 优先于 `/{id}`。 */
    @GetMapping("/export")
    @PreAuthorize("hasAuthority('exception:view')")
    public ResponseEntity<byte[]> export(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false, defaultValue = "xlsx") String format) {
        byte[] body = exportService.exportExceptions(TrackingController.tenant(), status, severity, format);
        String ext = "pdf".equalsIgnoreCase(format == null ? "" : format.trim()) ? "pdf" : "xlsx";
        String filename = "异常单_" + LocalDateTime.now().format(FILE_TS) + "." + ext;
        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(filename, StandardCharsets.UTF_8).build());
        headers.setContentType("pdf".equals(ext) ? MediaType.APPLICATION_PDF : XLSX);
        headers.setContentLength(body.length);
        return new ResponseEntity<>(body, headers, HttpStatus.OK);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('exception:view')")
    public R<TrackingDtos.ExceptionView> get(@PathVariable Long id) {
        return R.ok(service.get(TrackingController.tenant(), id));
    }

    @PostMapping("/{id}/assign")
    @PreAuthorize("hasAuthority('exception:assign')")
    public R<TrackingDtos.ExceptionView> assign(@PathVariable Long id,
                                                @RequestBody(required = false) Map<String, Object> body) {
        Object raw = body == null ? null : body.get("assignee");
        Long assignee = raw == null ? null : Long.valueOf(String.valueOf(raw));
        return R.ok(service.assign(TrackingController.tenant(), id, assignee));
    }

    @PostMapping("/{id}/escalate")
    @PreAuthorize("hasAuthority('exception:escalate')")
    public R<TrackingDtos.ExceptionView> escalate(@PathVariable Long id,
                                                  @RequestBody(required = false) Map<String, Object> body) {
        return R.ok(service.escalate(TrackingController.tenant(), id, str(body, "reason")));
    }

    @PostMapping("/{id}/ticket")
    @PreAuthorize("hasAuthority('exception:assign')")
    public R<TrackingDtos.ExceptionView> ticket(@PathVariable Long id,
                                                @RequestBody(required = false) Map<String, Object> body) {
        return R.ok(service.ticket(TrackingController.tenant(), id, str(body, "ticketNo")));
    }

    @PostMapping("/{id}/resolve")
    @PreAuthorize("hasAuthority('exception:resolve')")
    public R<TrackingDtos.ExceptionView> resolve(@PathVariable Long id,
                                                 @RequestBody(required = false) Map<String, Object> body) {
        return R.ok(service.resolve(TrackingController.tenant(), id, str(body, "solution")));
    }

    @PostMapping("/{id}/close")
    @PreAuthorize("hasAuthority('exception:close')")
    public R<TrackingDtos.ExceptionView> close(@PathVariable Long id) {
        return R.ok(service.close(TrackingController.tenant(), id));
    }

    @PostMapping("/{id}/reopen")
    @PreAuthorize("hasAuthority('exception:reopen')")
    public R<TrackingDtos.ExceptionView> reopen(@PathVariable Long id,
                                                @RequestBody(required = false) Map<String, Object> body) {
        return R.ok(service.reopen(TrackingController.tenant(), id, str(body, "reason")));
    }

    private static String str(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) return null;
        return String.valueOf(body.get(key));
    }
}
