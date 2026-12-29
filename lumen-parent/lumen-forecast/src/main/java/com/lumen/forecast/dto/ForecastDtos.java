package com.lumen.forecast.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 需求预测 DTO 容器（4.55）. */
public final class ForecastDtos {

    private ForecastDtos() {}

    /** 新建预测批次请求. */
    @Data
    public static class CreateRunRequest {

        @NotBlank
        private String dimensionType;

        @Size(max = 64)
        private String dimensionKey;

        @NotBlank
        private String granularity;

        @NotNull
        @Min(1)
        private Integer lookbackPeriods;

        @NotNull
        @Min(1)
        private Integer horizonPeriods;

        @NotNull
        private Integer confidencePct;

        @DecimalMin("0")
        private BigDecimal alertThreshold;

        /** 基准日，空则取服务端当天. */
        private LocalDate asOfDate;

        @Size(max = 500)
        private String remark;
    }

    /** 预测批次视图. */
    @Data
    public static class RunVO {
        private Long id;
        private Long tenantId;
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
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
        private List<ItemVO> items;
    }

    /** 预测明细视图. */
    @Data
    public static class ItemVO {
        private Long id;
        private Long tenantId;
        private Long runId;
        private Integer periodIndex;
        private LocalDate periodStart;
        private LocalDate periodEnd;
        private BigDecimal forecastQty;
        private BigDecimal lowerBound;
        private BigDecimal upperBound;
        private BigDecimal actualQty;
        private BigDecimal absError;
        private Boolean alertFlag;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
    }
}
