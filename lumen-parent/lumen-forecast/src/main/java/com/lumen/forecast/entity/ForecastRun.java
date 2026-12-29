package com.lumen.forecast.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 需求预测批次（4.55）：PENDING → RUNNING → COMPLETED/FAILED；COMPLETED → RECALIBRATED. */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_forecast_run")
public class ForecastRun extends BaseEntity {

    private String runNo;

    private String forecastType;

    private String dimensionType;

    private String dimensionKey;

    private String granularity;

    private Integer lookbackPeriods;

    private Integer horizonPeriods;

    private Integer confidencePct;

    private BigDecimal alertThreshold;

    private LocalDate asOfDate;

    private String status;

    private String failReason;

    private BigDecimal mape;

    private LocalDateTime startedAt;

    private LocalDateTime completedAt;

    private LocalDateTime recalibratedAt;

    private String remark;
}
