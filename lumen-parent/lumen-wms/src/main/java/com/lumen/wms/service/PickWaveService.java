package com.lumen.wms.service;

import com.lumen.common.api.PageResult;
import com.lumen.wms.dto.PickWaveDtos;

/** 拣货波次服务（4.54）：PENDING → PICKING → COMPLETED / CANCELLED. */
public interface PickWaveService {

    PageResult<PickWaveDtos.PickWaveVO> page(long pageNum, long pageSize, String keyword,
                                             Long warehouseId, String status);

    /** 主单 VO（不含任务）. */
    PickWaveDtos.PickWaveVO getById(Long id);

    /** 详情 VO（含任务）. */
    PickWaveDtos.PickWaveVO getDetail(Long id);

    /** 新建波次：按活动 PICKING 出库行剩余未拣量生成任务. */
    PickWaveDtos.PickWaveVO create(PickWaveDtos.CreateWaveRequest req);

    /** 任务拣货：委托 OutboundService.pickLine，返回刷新后的波次详情. */
    PickWaveDtos.PickWaveVO pickTask(Long waveId, Long taskId, PickWaveDtos.PickTaskRequest req);

    /** 仅 PENDING 可取消：任务全置 CANCELLED. */
    PickWaveDtos.PickWaveVO cancel(Long waveId);
}
