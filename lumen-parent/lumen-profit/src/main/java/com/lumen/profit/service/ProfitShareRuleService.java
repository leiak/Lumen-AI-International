package com.lumen.profit.service;

import com.lumen.common.api.PageResult;
import com.lumen.profit.dto.ProfitDtos;

/** 分润规则服务（4.56）. */
public interface ProfitShareRuleService {

    PageResult<ProfitDtos.ShareRuleVO> page(long pageNum, long pageSize, String status,
                                            String partnerType, String keyword);

    /** 新建 ACTIVE 规则；同一合作方同时只能有一条 ACTIVE. */
    ProfitDtos.ShareRuleVO create(ProfitDtos.CreateShareRuleRequest req);

    /** 停用规则：ACTIVE → DISABLED. */
    ProfitDtos.ShareRuleVO disable(Long id);
}
