package com.lumen.profit.controller;

import com.lumen.common.api.PageResult;
import com.lumen.common.api.R;
import com.lumen.common.audit.Audit;
import com.lumen.common.security.SecurityUtil;
import com.lumen.common.tenant.TenantContext;
import com.lumen.profit.dto.ProfitDtos;
import com.lumen.profit.service.ProfitSettlementService;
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

/** 分润结算单 REST 控制器（4.63）：列表 / 详情 / 创建 / 对账确认 / 付款 / 取消. */
@RestController
@RequestMapping("/api/v1/profit/settlements")
@RequiredArgsConstructor
public class ProfitSettlementController {

    private final ProfitSettlementService svc;

    @GetMapping
    @PreAuthorize("hasAuthority('profit:settlement:list')")
    public R<PageResult<ProfitDtos.SettlementVO>> page(@RequestParam(defaultValue = "1") long pageNum,
                                                       @RequestParam(defaultValue = "20") long pageSize,
                                                       @RequestParam(required = false) String status,
                                                       @RequestParam(required = false) String partnerType,
                                                       @RequestParam(required = false) String keyword) {
        return R.ok(svc.page(pageNum, pageSize, status, partnerType, keyword));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('profit:settlement:view')")
    public R<ProfitDtos.SettlementVO> get(@PathVariable Long id) {
        return R.ok(svc.getDetail(id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('profit:settlement:create')")
    @Audit(action = "create", resource = "profit-settlement")
    public R<ProfitDtos.SettlementVO> create(@RequestBody ProfitDtos.CreateSettlementRequest req) {
        return R.ok(svc.create(req, SecurityUtil.getCurrentUserId()));
    }

    @PostMapping("/{id}/confirm")
    @PreAuthorize("hasAuthority('profit:settlement:confirm')")
    @Audit(action = "confirm", resource = "profit-settlement")
    public R<ProfitDtos.SettlementVO> confirm(@PathVariable Long id) {
        return R.ok(svc.confirm(id, SecurityUtil.getCurrentUserId()));
    }

    @PostMapping("/{id}/pay")
    @PreAuthorize("hasAuthority('profit:settlement:pay')")
    @Audit(action = "pay", resource = "profit-settlement")
    public R<ProfitDtos.SettlementVO> pay(@PathVariable Long id,
                                          @Valid @RequestBody ProfitDtos.PaySettlementRequest req) {
        return R.ok(svc.pay(id, req, SecurityUtil.getCurrentUserId()));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('profit:settlement:cancel')")
    @Audit(action = "cancel", resource = "profit-settlement")
    public R<ProfitDtos.SettlementVO> cancel(@PathVariable Long id,
                                             @Valid @RequestBody ProfitDtos.CancelSettlementRequest req) {
        return R.ok(svc.cancel(id, req, SecurityUtil.getCurrentUserId()));
    }
}
