package com.lumen.wms.service;

import com.lumen.common.api.PageResult;
import com.lumen.wms.dto.MoveDtos;

/** 移库单服务（4.54）：同仓库位间移库 DRAFT → DONE/CANCELLED. */
public interface InventoryMoveService {

    PageResult<MoveDtos.MoveOrderVO> page(long pageNum, long pageSize, String keyword,
                                          Long warehouseId, String status);

    /** 主单 VO（不含行）. */
    MoveDtos.MoveOrderVO getById(Long id);

    /** 详情 VO（含行）. */
    MoveDtos.MoveOrderVO getDetail(Long id);

    MoveDtos.MoveOrderVO create(MoveDtos.CreateMoveRequest req);

    MoveDtos.MoveOrderVO update(Long id, MoveDtos.UpdateMoveRequest req);

    void delete(Long id);

    /** DRAFT → DONE：校验后原子转移库存并发布 wms.move.completed. */
    MoveDtos.MoveOrderVO execute(Long id);

    /** DRAFT → CANCELLED. */
    MoveDtos.MoveOrderVO cancel(Long id);
}
