package com.lumen.forecast.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.lumen.extension.outbox.DomainEvent;
import lombok.Getter;

import java.math.BigDecimal;

/**
 * 需求预测事件家族（4.55）：一键一类、逐键注册，避免 outbox 毒丸.
 *
 * <p>4 个事件键：{@code forecast.completed} / {@code forecast.failed} /
 * {@code forecast.recalibrated} / {@code demand.alert}. 子类各自提供
 * {@code @JsonCreator} 构造器供 {@code OutboxDispatcher} 用 Jackson 反序列化.
 */
@Getter
public abstract class ForecastEvent extends DomainEvent {

    public static final String COMPLETED = "forecast.completed";
    public static final String FAILED = "forecast.failed";
    public static final String RECALIBRATED = "forecast.recalibrated";
    public static final String DEMAND_ALERT = "demand.alert";

    public static final String AT_RUN = "FORECAST_RUN";

    private final Long tenantId;
    private final Long runId;
    private final String aggregateType;

    protected ForecastEvent(Long tenantId, Long runId, String aggregateType) {
        this.tenantId = tenantId;
        this.runId = runId;
        this.aggregateType = aggregateType;
    }

    @Override
    public String aggregateType() {
        return aggregateType;
    }

    @Override
    public String aggregateId() {
        return String.valueOf(runId);
    }

    @Override
    public Long tenantId() {
        return tenantId;
    }

    public static Completed completed(Long tenantId, Long runId, Integer itemCount,
                                      Integer alertCount, BigDecimal totalForecastQty) {
        return new Completed(tenantId, runId, itemCount, alertCount, totalForecastQty, AT_RUN);
    }

    public static Failed failed(Long tenantId, Long runId, String failReason) {
        return new Failed(tenantId, runId, failReason, AT_RUN);
    }

    public static Recalibrated recalibrated(Long tenantId, Long runId, Integer itemCount, BigDecimal mape) {
        return new Recalibrated(tenantId, runId, itemCount, mape, AT_RUN);
    }

    public static DemandAlert demandAlert(Long tenantId, Long runId, Integer alertCount,
                                          BigDecimal maxForecastQty, BigDecimal threshold) {
        return new DemandAlert(tenantId, runId, alertCount, maxForecastQty, threshold, AT_RUN);
    }

    /** 预测完成（已落明细）. */
    @Getter
    public static class Completed extends ForecastEvent {
        private final Integer itemCount;
        private final Integer alertCount;
        private final BigDecimal totalForecastQty;

        @JsonCreator
        public Completed(@JsonProperty("tenantId") Long tenantId,
                         @JsonProperty("runId") Long runId,
                         @JsonProperty("itemCount") Integer itemCount,
                         @JsonProperty("alertCount") Integer alertCount,
                         @JsonProperty("totalForecastQty") BigDecimal totalForecastQty,
                         @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, runId, aggregateType == null ? AT_RUN : aggregateType);
            this.itemCount = itemCount;
            this.alertCount = alertCount;
            this.totalForecastQty = totalForecastQty;
        }

        @Override
        public String eventType() {
            return COMPLETED;
        }
    }

    /** 预测失败（已记录 fail_reason）. */
    @Getter
    public static class Failed extends ForecastEvent {
        private final String failReason;

        @JsonCreator
        public Failed(@JsonProperty("tenantId") Long tenantId,
                      @JsonProperty("runId") Long runId,
                      @JsonProperty("failReason") String failReason,
                      @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, runId, aggregateType == null ? AT_RUN : aggregateType);
            this.failReason = failReason;
        }

        @Override
        public String eventType() {
            return FAILED;
        }
    }

    /** 预测偏差校准完成. */
    @Getter
    public static class Recalibrated extends ForecastEvent {
        private final Integer itemCount;
        private final BigDecimal mape;

        @JsonCreator
        public Recalibrated(@JsonProperty("tenantId") Long tenantId,
                            @JsonProperty("runId") Long runId,
                            @JsonProperty("itemCount") Integer itemCount,
                            @JsonProperty("mape") BigDecimal mape,
                            @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, runId, aggregateType == null ? AT_RUN : aggregateType);
            this.itemCount = itemCount;
            this.mape = mape;
        }

        @Override
        public String eventType() {
            return RECALIBRATED;
        }
    }

    /** 需求预警（预测值超阈值）. */
    @Getter
    public static class DemandAlert extends ForecastEvent {
        private final Integer alertCount;
        private final BigDecimal maxForecastQty;
        private final BigDecimal threshold;

        @JsonCreator
        public DemandAlert(@JsonProperty("tenantId") Long tenantId,
                           @JsonProperty("runId") Long runId,
                           @JsonProperty("alertCount") Integer alertCount,
                           @JsonProperty("maxForecastQty") BigDecimal maxForecastQty,
                           @JsonProperty("threshold") BigDecimal threshold,
                           @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, runId, aggregateType == null ? AT_RUN : aggregateType);
            this.alertCount = alertCount;
            this.maxForecastQty = maxForecastQty;
            this.threshold = threshold;
        }

        @Override
        public String eventType() {
            return DEMAND_ALERT;
        }
    }
}
