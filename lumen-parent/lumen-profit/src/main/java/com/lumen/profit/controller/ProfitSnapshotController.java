package com.lumen.profit.controller;

import com.lumen.common.api.PageResult;
import com.lumen.common.api.R;
import com.lumen.common.audit.Audit;
import com.lumen.profit.dto.ProfitDtos;
import com.lumen.profit.service.ProfitSnapshotService;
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

/** 利润快照 REST 控制器（4.56）：列表 / 详情 / 创建 / 核算. */
@RestController
@RequestMapping("/api/v1/profit/snapshots")
@RequiredArgsConstructor
public class ProfitSnapshotController {

    private final ProfitSnapshotService svc;

    @GetMapping
    @PreAuthorize("hasAuthority('profit:snapshot:list')")
    public R<PageResult<ProfitDtos.SnapshotVO>> page(@RequestParam(defaultValue = "1") long pageNum,
                                                     @RequestParam(defaultValue = "20") long pageSize,
                                                     @RequestParam(required = false) String status,
                                                     @RequestParam(required = false) Long orderId,
                                                     @RequestParam(required = false) String keyword) {
        return R.ok(svc.page(pageNum, pageSize, status, orderId, keyword));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('profit:snapshot:view')")
    public R<ProfitDtos.SnapshotVO> get(@PathVariable Long id) {
        return R.ok(svc.getDetail(id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('profit:snapshot:create')")
    @Audit(action = "create", resource = "profit-snapshot")
    public R<ProfitDtos.SnapshotVO> create(@Valid @RequestBody ProfitDtos.CreateSnapshotRequest req) {
        return R.ok(svc.create(req));
    }

    @PostMapping("/{id}/compute")
    @PreAuthorize("hasAuthority('profit:snapshot:compute')")
    @Audit(action = "compute", resource = "profit-snapshot")
    public R<ProfitDtos.SnapshotVO> compute(@PathVariable Long id) {
        return R.ok(svc.compute(id));
    }
}
