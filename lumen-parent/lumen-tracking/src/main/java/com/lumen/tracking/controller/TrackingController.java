package com.lumen.tracking.controller;

import com.lumen.common.api.R;
import com.lumen.common.tenant.TenantContext;
import com.lumen.tracking.TrackingErrorCode;
import com.lumen.tracking.TrackingException;
import com.lumen.tracking.dto.TrackingDtos;
import com.lumen.tracking.service.TrackingIngestService;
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

/** 管理端跟踪事件接口. */
@RestController
@RequestMapping("/api/v1/tracking")
@RequiredArgsConstructor
public class TrackingController {
    private final TrackingIngestService service;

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
