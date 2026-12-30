package com.lumen.profit.controller;

import com.lumen.common.api.PageResult;
import com.lumen.common.api.R;
import com.lumen.common.audit.Audit;
import com.lumen.profit.dto.ProfitDtos;
import com.lumen.profit.service.ProfitShareRuleService;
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

/** 分润规则 REST 控制器（4.56）：列表 / 新建 / 停用. */
@RestController
@RequestMapping("/api/v1/profit/share-rules")
@RequiredArgsConstructor
public class ProfitShareRuleController {

    private final ProfitShareRuleService svc;

    @GetMapping
    @PreAuthorize("hasAuthority('profit:rule:list')")
    public R<PageResult<ProfitDtos.ShareRuleVO>> page(@RequestParam(defaultValue = "1") long pageNum,
                                                      @RequestParam(defaultValue = "20") long pageSize,
                                                      @RequestParam(required = false) String status,
                                                      @RequestParam(required = false) String partnerType,
                                                      @RequestParam(required = false) String keyword) {
        return R.ok(svc.page(pageNum, pageSize, status, partnerType, keyword));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('profit:rule:create')")
    @Audit(action = "create", resource = "profit-share-rule")
    public R<ProfitDtos.ShareRuleVO> create(@Valid @RequestBody ProfitDtos.CreateShareRuleRequest req) {
        return R.ok(svc.create(req));
    }

    @PostMapping("/{id}/disable")
    @PreAuthorize("hasAuthority('profit:rule:disable')")
    @Audit(action = "disable", resource = "profit-share-rule")
    public R<ProfitDtos.ShareRuleVO> disable(@PathVariable Long id) {
        return R.ok(svc.disable(id));
    }
}
