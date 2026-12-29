package com.lumen.wms.controller;

import com.lumen.common.api.PageResult;
import com.lumen.common.api.R;
import com.lumen.common.audit.Audit;
import com.lumen.wms.dto.MoveDtos;
import com.lumen.wms.service.InventoryMoveService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 移库单 REST 控制器（4.54）：DRAFT 建单/改单/删单/取消 + 原子执行. */
@RestController
@RequestMapping("/api/v1/wms/move-orders")
@RequiredArgsConstructor
public class InventoryMoveController {

    private final InventoryMoveService svc;

    @GetMapping
    @PreAuthorize("hasAuthority('wms:move:list')")
    public R<PageResult<MoveDtos.MoveOrderVO>> page(@RequestParam(defaultValue = "1") long pageNum,
                                                    @RequestParam(defaultValue = "20") long pageSize,
                                                    @RequestParam(required = false) String keyword,
                                                    @RequestParam(required = false) Long warehouseId,
                                                    @RequestParam(required = false) String status) {
        return R.ok(svc.page(pageNum, pageSize, keyword, warehouseId, status));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('wms:move:list')")
    public R<MoveDtos.MoveOrderVO> get(@PathVariable Long id) {
        return R.ok(svc.getDetail(id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('wms:move:create')")
    @Audit(action = "create", resource = "wms-move")
    public R<MoveDtos.MoveOrderVO> create(@Valid @RequestBody MoveDtos.CreateMoveRequest req) {
        return R.ok(svc.create(req));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('wms:move:update')")
    @Audit(action = "update", resource = "wms-move")
    public R<MoveDtos.MoveOrderVO> update(@PathVariable Long id,
                                          @Valid @RequestBody MoveDtos.UpdateMoveRequest req) {
        return R.ok(svc.update(id, req));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('wms:move:update')")
    @Audit(action = "delete", resource = "wms-move")
    public R<Void> delete(@PathVariable Long id) {
        svc.delete(id);
        return R.ok(null);
    }

    @PostMapping("/{id}/execute")
    @PreAuthorize("hasAuthority('wms:move:execute')")
    @Audit(action = "execute", resource = "wms-move")
    public R<MoveDtos.MoveOrderVO> execute(@PathVariable Long id) {
        return R.ok(svc.execute(id));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('wms:move:cancel')")
    @Audit(action = "cancel", resource = "wms-move")
    public R<MoveDtos.MoveOrderVO> cancel(@PathVariable Long id) {
        return R.ok(svc.cancel(id));
    }
}
