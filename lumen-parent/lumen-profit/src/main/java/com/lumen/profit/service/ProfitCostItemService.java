package com.lumen.profit.service;

import com.lumen.common.api.PageResult;
import com.lumen.profit.dto.ProfitDtos;

/** 订单成本归集服务（4.56）. */
public interface ProfitCostItemService {

    /** 分页列表（id 倒序，可按委托单/成本类型过滤）. */
    PageResult<ProfitDtos.CostItemVO> page(long pageNum, long pageSize, Long orderId, String costType);

    /** 录入成本行：校验委托单/段/类型/金额/币种汇率，折算本币并发布 profit.cost.recorded. */
    ProfitDtos.CostItemVO create(ProfitDtos.CreateCostItemRequest req);
}
