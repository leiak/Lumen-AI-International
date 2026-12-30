package com.lumen.profit.controller;

import com.lumen.common.api.PageResult;
import com.lumen.common.api.R;
import com.lumen.common.audit.Audit;
import com.lumen.profit.dto.ProfitDtos;
import com.lumen.profit.service.ProfitCostItemService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 订单成本归集 REST 控制器（4.56）：列表 / 录入成本行. */
@RestController
@RequestMapping("/api/v1/profit/cost-items")
@RequiredArgsConstructor
public class ProfitCostItemController {

    private final ProfitCostItemService svc;

    @GetMapping
    @PreAuthorize("hasAuthority('profit:cost:list')")
    public R<PageResult<ProfitDtos.CostItemVO>> page(@RequestParam(defaultValue = "1") long pageNum,
                                                     @RequestParam(defaultValue = "20") long pageSize,
                                                     @RequestParam(required = false) Long orderId,
                                                     @RequestParam(required = false) String costType) {
        return R.ok(svc.page(pageNum, pageSize, orderId, costType));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('profit:cost:create')")
    @Audit(action = "create", resource = "profit-cost-item")
    public R<ProfitDtos.CostItemVO> create(@Valid @RequestBody ProfitDtos.CreateCostItemRequest req) {
        return R.ok(svc.create(req));
    }
}
