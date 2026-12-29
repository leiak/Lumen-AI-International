package com.lumen.forecast.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lumen.forecast.entity.ForecastRun;
import org.apache.ibatis.annotations.Mapper;

/** 预测批次 Mapper. */
@Mapper
public interface ForecastRunMapper extends BaseMapper<ForecastRun> {
}
