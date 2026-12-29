package com.lumen.wms.controller;

import com.lumen.common.api.PageResult;
import com.lumen.common.api.R;
import com.lumen.common.audit.Audit;
import com.lumen.wms.dto.StockCountDtos;
import com.lumen.wms.service.StockCountService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 盘点单 REST 控制器（4.54）：快照 → 录数/补行 → 提交 → 差异调整/零差异关单. */
@RestController
@RequestMapping("/api/v1/wms/stock-counts")
@RequiredArgsConstructor
public class StockCountController {

    private final StockCountService svc;

    @GetMapping
    @PreAuthorize("hasAuthority('wms:count:list')")
    public R<PageResult<StockCountDtos.StockCountVO>> page(@RequestParam(defaultValue = "1") long pageNum,
                                                           @RequestParam(defaultValue = "20") long pageSize,
                                                           @RequestParam(required = false) String keyword,
                                                           @RequestParam(required = false) Long warehouseId,
                                                           @RequestParam(required = false) String status) {
        return R.ok(svc.page(pageNum, pageSize, keyword, warehouseId, status));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('wms:count:list')")
    public R<StockCountDtos.StockCountVO> get(@PathVariable Long id) {
        return R.ok(svc.getDetail(id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('wms:count:create')")
    @Audit(action = "create", resource = "wms-stock-count")
    public R<StockCountDtos.StockCountVO> create(@Valid @RequestBody StockCountDtos.CreateStockCountRequest req) {
        return R.ok(svc.create(req));
    }

    @PostMapping("/{id}/start")
    @PreAuthorize("hasAuthority('wms:count:start')")
    @Audit(action = "start", resource = "wms-stock-count")
    public R<StockCountDtos.StockCountVO> start(@PathVariable Long id) {
        return R.ok(svc.start(id));
    }

    @PostMapping("/{id}/lines")
    @PreAuthorize("hasAuthority('wms:count:update')")
    @Audit(action = "add-line", resource = "wms-stock-count")
    public R<StockCountDtos.StockCountVO> addLine(@PathVariable Long id,
                                                  @Valid @RequestBody StockCountDtos.AddCountLineRequest req) {
        return R.ok(svc.addLine(id, req));
    }

    @PutMapping("/{id}/lines/{lineId}")
    @PreAuthorize("hasAuthority('wms:count:update')")
    @Audit(action = "update-line", resource = "wms-stock-count")
    public R<StockCountDtos.StockCountVO> updateLine(@PathVariable Long id, @PathVariable Long lineId,
                                                     @Valid @RequestBody StockCountDtos.UpdateCountLineRequest req) {
        return R.ok(svc.updateLine(id, lineId, req));
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("hasAuthority('wms:count:submit')")
    @Audit(action = "submit", resource = "wms-stock-count")
    public R<StockCountDtos.StockCountVO> submit(@PathVariable Long id) {
        return R.ok(svc.submit(id));
    }

    @PostMapping("/{id}/adjust")
    @PreAuthorize("hasAuthority('wms:count:adjust')")
    @Audit(action = "adjust", resource = "wms-stock-count")
    public R<StockCountDtos.StockCountVO> adjust(@PathVariable Long id) {
        return R.ok(svc.adjust(id));
    }

    @PostMapping("/{id}/close")
    @PreAuthorize("hasAuthority('wms:count:close')")
    @Audit(action = "close", resource = "wms-stock-count")
    public R<StockCountDtos.StockCountVO> close(@PathVariable Long id) {
        return R.ok(svc.close(id));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('wms:count:cancel')")
    @Audit(action = "cancel", resource = "wms-stock-count")
    public R<StockCountDtos.StockCountVO> cancel(@PathVariable Long id) {
        return R.ok(svc.cancel(id));
    }
}
