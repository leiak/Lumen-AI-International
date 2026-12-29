package com.lumen.forecast.service;

import com.lumen.common.api.PageResult;
import com.lumen.forecast.dto.ForecastDtos;

/** 预测批次服务（4.55）. */
public interface ForecastRunService {

    PageResult<ForecastDtos.RunVO> page(long pageNum, long pageSize, String status,
                                        String dimensionType, String keyword);

    ForecastDtos.RunVO getDetail(Long id);

    ForecastDtos.RunVO create(ForecastDtos.CreateRunRequest req);

    ForecastDtos.RunVO execute(Long id);

    ForecastDtos.RunVO recalibrate(Long id);
}
