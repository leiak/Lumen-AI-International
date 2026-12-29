package com.lumen.forecast;

/** 需求预测域常量（4.55）. */
public final class ForecastConstants {

    private ForecastConstants() {}

    /** 状态机 code. */
    public static final String SM_RUN = "FORECAST_RUN";

    /** 编号规则 code（前缀 FC）. */
    public static final String NO_RUN = "FORECAST_RUN";

    /** 预测类型：货量预测（本轮唯一实现）. */
    public static final String TYPE_VOLUME = "VOLUME";

    // ---- 批次状态 ----
    public static final String RUN_PENDING = "PENDING";
    public static final String RUN_RUNNING = "RUNNING";
    public static final String RUN_COMPLETED = "COMPLETED";
    public static final String RUN_FAILED = "FAILED";
    public static final String RUN_RECALIBRATED = "RECALIBRATED";

    // ---- 维度 ----
    public static final String DIM_GLOBAL = "GLOBAL";
    public static final String DIM_CUSTOMER = "CUSTOMER";
    public static final String DIM_ROUTE = "ROUTE";

    // ---- 粒度 ----
    public static final String GRAN_DAY = "DAY";
    public static final String GRAN_WEEK = "WEEK";
    public static final String GRAN_MONTH = "MONTH";

    /** 默认置信档（%）. */
    public static final int DEFAULT_CONFIDENCE = 90;

    /** 事件聚合类型. */
    public static final String AGGREGATE_RUN = "FORECAST_RUN";
}
