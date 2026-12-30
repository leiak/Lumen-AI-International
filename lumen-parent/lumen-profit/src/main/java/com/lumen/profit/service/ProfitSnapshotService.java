package com.lumen.profit.service;

import com.lumen.common.api.PageResult;
import com.lumen.profit.dto.ProfitDtos;

/** 利润快照 / 成本分摊 / 分润服务（4.56）. */
public interface ProfitSnapshotService {

    PageResult<ProfitDtos.SnapshotVO> page(long pageNum, long pageSize, String status,
                                           Long orderId, String keyword);

    /** 详情（含段级分摊明细与分润明细）. */
    ProfitDtos.SnapshotVO getDetail(Long id);

    /** 创建 PENDING 快照（版本号 = 该单已有快照数 + 1）. */
    ProfitDtos.SnapshotVO create(ProfitDtos.CreateSnapshotRequest req);

    /** 执行核算：PENDING → RUNNING → COMPLETED/FAILED（内部失败不抛 5xx，落 FAILED 并发事件）. */
    ProfitDtos.SnapshotVO compute(Long id);
}
