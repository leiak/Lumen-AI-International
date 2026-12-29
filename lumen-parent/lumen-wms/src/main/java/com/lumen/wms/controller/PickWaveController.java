package com.lumen.wms.controller;

import com.lumen.common.api.PageResult;
import com.lumen.common.api.R;
import com.lumen.common.audit.Audit;
import com.lumen.wms.dto.PickWaveDtos;
import com.lumen.wms.service.PickWaveService;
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

/** 拣货波次 REST 控制器（4.54）：多单合批建波次 → 逐任务拣货 → 全拣完 COMPLETED. */
@RestController
@RequestMapping("/api/v1/wms/pick-waves")
@RequiredArgsConstructor
public class PickWaveController {

    private final PickWaveService svc;

    @GetMapping
    @PreAuthorize("hasAuthority('wms:wave:list')")
    public R<PageResult<PickWaveDtos.PickWaveVO>> page(@RequestParam(defaultValue = "1") long pageNum,
                                                       @RequestParam(defaultValue = "20") long pageSize,
                                                       @RequestParam(required = false) String keyword,
                                                       @RequestParam(required = false) Long warehouseId,
                                                       @RequestParam(required = false) String status) {
        return R.ok(svc.page(pageNum, pageSize, keyword, warehouseId, status));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('wms:wave:list')")
    public R<PickWaveDtos.PickWaveVO> get(@PathVariable Long id) {
        return R.ok(svc.getDetail(id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('wms:wave:create')")
    @Audit(action = "create", resource = "wms-wave")
    public R<PickWaveDtos.PickWaveVO> create(@Valid @RequestBody PickWaveDtos.CreateWaveRequest req) {
        return R.ok(svc.create(req));
    }

    @PostMapping("/{id}/tasks/{taskId}/pick")
    @PreAuthorize("hasAuthority('wms:wave:pick')")
    @Audit(action = "pick", resource = "wms-wave")
    public R<PickWaveDtos.PickWaveVO> pick(@PathVariable Long id, @PathVariable Long taskId,
                                           @Valid @RequestBody PickWaveDtos.PickTaskRequest req) {
        return R.ok(svc.pickTask(id, taskId, req));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('wms:wave:cancel')")
    @Audit(action = "cancel", resource = "wms-wave")
    public R<PickWaveDtos.PickWaveVO> cancel(@PathVariable Long id) {
        return R.ok(svc.cancel(id));
    }
}
