package com.lumen.tracking.controller;

import com.lumen.common.api.R;
import com.lumen.tracking.dto.TrackingDtos;
import com.lumen.tracking.service.EtaService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 管理端 ETA 接口. */
@RestController
@RequestMapping("/api/v1/etas")
@RequiredArgsConstructor
public class EtaController {
    private final EtaService service;

    @PostMapping("/generate")
    @PreAuthorize("hasAuthority('eta:generate')")
    public R<TrackingDtos.EtaView> generate(@Valid @RequestBody TrackingDtos.EtaRequest body) {
        return R.ok(service.generate(TrackingController.tenant(), body));
    }

    @PostMapping("/refresh")
    @PreAuthorize("hasAuthority('eta:refresh')")
    public R<TrackingDtos.EtaView> refresh(@Valid @RequestBody TrackingDtos.EtaRequest body) {
        return R.ok(service.refresh(TrackingController.tenant(), body));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('eta:view')")
    public R<TrackingDtos.EtaView> get(@PathVariable Long id) {
        return R.ok(service.get(TrackingController.tenant(), id));
    }

    @PostMapping("/{id}/confirm")
    @PreAuthorize("hasAuthority('eta:confirm')")
    public R<TrackingDtos.EtaView> confirm(@PathVariable Long id) {
        return R.ok(service.confirm(TrackingController.tenant(), id));
    }
}
