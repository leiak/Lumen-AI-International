package com.lumen.wms.service;

import com.lumen.common.api.PageResult;
import com.lumen.wms.dto.StockCountDtos;

/** 盘点单服务（4.54）：DRAFT → COUNTING → SUBMITTED → ADJUSTED/CLOSED（CANCELLED）. */
public interface StockCountService {

    PageResult<StockCountDtos.StockCountVO> page(long pageNum, long pageSize, String keyword,
                                                 Long warehouseId, String status);

    /** 主单 VO（不含行）. */
    StockCountDtos.StockCountVO getById(Long id);

    /** 详情 VO（含行）. */
    StockCountDtos.StockCountVO getDetail(Long id);

    StockCountDtos.StockCountVO create(StockCountDtos.CreateStockCountRequest req);

    /** DRAFT → COUNTING：按范围快照 qty>0 库存生成行. */
    StockCountDtos.StockCountVO start(Long id);

    /** COUNTING：补盘盈行（book_qty=0）. */
    StockCountDtos.StockCountVO addLine(Long id, StockCountDtos.AddCountLineRequest req);

    /** COUNTING：录入/修改实盘数. */
    StockCountDtos.StockCountVO updateLine(Long id, Long lineId, StockCountDtos.UpdateCountLineRequest req);

    /** COUNTING → SUBMITTED：计算差异. */
    StockCountDtos.StockCountVO submit(Long id);

    /** SUBMITTED → ADJUSTED：按差异调账并发布 wms.count.adjusted. */
    StockCountDtos.StockCountVO adjust(Long id);

    /** SUBMITTED → CLOSED：仅零差异允许关闭. */
    StockCountDtos.StockCountVO close(Long id);

    /** DRAFT/COUNTING → CANCELLED. */
    StockCountDtos.StockCountVO cancel(Long id);
}
