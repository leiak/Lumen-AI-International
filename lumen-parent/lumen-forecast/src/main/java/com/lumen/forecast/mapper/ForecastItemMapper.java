package com.lumen.forecast.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lumen.forecast.entity.ForecastItem;
import org.apache.ibatis.annotations.Mapper;

/** 预测明细 Mapper. */
@Mapper
public interface ForecastItemMapper extends BaseMapper<ForecastItem> {
}
