package com.lumen.forecast.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 需求预测明细（4.55）：每预测期一行，含点预测、置信区间与校准结果. */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_forecast_item")
public class ForecastItem extends BaseEntity {

    private Long runId;

    private Integer periodIndex;

    private LocalDate periodStart;

    private LocalDate periodEnd;

    private BigDecimal forecastQty;

    private BigDecimal lowerBound;

    private BigDecimal upperBound;

    private BigDecimal actualQty;

    private BigDecimal absError;

    /** 1=预测值超阈值. */
    private Integer alertFlag;
}
