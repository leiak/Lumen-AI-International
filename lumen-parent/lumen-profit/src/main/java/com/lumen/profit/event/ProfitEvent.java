package com.lumen.profit.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.lumen.extension.outbox.DomainEvent;
import lombok.Getter;

import java.math.BigDecimal;

/**
 * 分润与成本分摊事件家族（4.56）：一键一类、逐键注册，避免 outbox 毒丸.
 *
 * <p>4 个事件键：{@code profit.cost.recorded} / {@code profit.snapshot.completed} /
 * {@code profit.snapshot.failed} / {@code profit.shared}.
 */
@Getter
public abstract class ProfitEvent extends DomainEvent {

    public static final String COST_RECORDED = "profit.cost.recorded";
    public static final String SNAPSHOT_COMPLETED = "profit.snapshot.completed";
    public static final String SNAPSHOT_FAILED = "profit.snapshot.failed";
    public static final String SHARED = "profit.shared";

    public static final String AT_SNAPSHOT = "PROFIT_SNAPSHOT";
    public static final String AT_COST_ITEM = "COST_ITEM";

    private final Long tenantId;
    private final String aggregateType;

    protected ProfitEvent(Long tenantId, String aggregateType) {
        this.tenantId = tenantId;
        this.aggregateType = aggregateType;
    }

    @Override
    public String aggregateType() {
        return aggregateType;
    }

    @Override
    public Long tenantId() {
        return tenantId;
    }

    public static CostRecorded costRecorded(Long tenantId, Long costItemId, Long orderId,
                                            Long segmentId, String costType, BigDecimal baseAmount) {
        return new CostRecorded(tenantId, costItemId, orderId, segmentId, costType, baseAmount, AT_COST_ITEM);
    }

    public static Completed completed(Long tenantId, Long snapshotId, Long orderId,
                                      BigDecimal revenueAmount, BigDecimal costAmount,
                                      BigDecimal grossProfit, BigDecimal shareTotal, Integer itemCount) {
        return new Completed(tenantId, snapshotId, orderId, revenueAmount, costAmount,
                grossProfit, shareTotal, itemCount, AT_SNAPSHOT);
    }

    public static Failed failed(Long tenantId, Long snapshotId, Long orderId, String failReason) {
        return new Failed(tenantId, snapshotId, orderId, failReason, AT_SNAPSHOT);
    }

    public static Shared shared(Long tenantId, Long snapshotId, Long orderId,
                                BigDecimal shareTotal, Integer shareCount) {
        return new Shared(tenantId, snapshotId, orderId, shareTotal, shareCount, AT_SNAPSHOT);
    }

    /** 成本行已录入. */
    @Getter
    public static class CostRecorded extends ProfitEvent {
        private final Long costItemId;
        private final Long orderId;
        private final Long segmentId;
        private final String costType;
        private final BigDecimal baseAmount;

        @JsonCreator
        public CostRecorded(@JsonProperty("tenantId") Long tenantId,
                            @JsonProperty("costItemId") Long costItemId,
                            @JsonProperty("orderId") Long orderId,
                            @JsonProperty("segmentId") Long segmentId,
                            @JsonProperty("costType") String costType,
                            @JsonProperty("baseAmount") BigDecimal baseAmount,
                            @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateType == null ? AT_COST_ITEM : aggregateType);
            this.costItemId = costItemId;
            this.orderId = orderId;
            this.segmentId = segmentId;
            this.costType = costType;
            this.baseAmount = baseAmount;
        }

        @Override
        public String eventType() {
            return COST_RECORDED;
        }

        @Override
        public String aggregateId() {
            return String.valueOf(costItemId);
        }
    }

    /** 利润快照核算完成. */
    @Getter
    public static class Completed extends ProfitEvent {
        private final Long snapshotId;
        private final Long orderId;
        private final BigDecimal revenueAmount;
        private final BigDecimal costAmount;
        private final BigDecimal grossProfit;
        private final BigDecimal shareTotal;
        private final Integer itemCount;

        @JsonCreator
        public Completed(@JsonProperty("tenantId") Long tenantId,
                         @JsonProperty("snapshotId") Long snapshotId,
                         @JsonProperty("orderId") Long orderId,
                         @JsonProperty("revenueAmount") BigDecimal revenueAmount,
                         @JsonProperty("costAmount") BigDecimal costAmount,
                         @JsonProperty("grossProfit") BigDecimal grossProfit,
                         @JsonProperty("shareTotal") BigDecimal shareTotal,
                         @JsonProperty("itemCount") Integer itemCount,
                         @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateType == null ? AT_SNAPSHOT : aggregateType);
            this.snapshotId = snapshotId;
            this.orderId = orderId;
            this.revenueAmount = revenueAmount;
            this.costAmount = costAmount;
            this.grossProfit = grossProfit;
            this.shareTotal = shareTotal;
            this.itemCount = itemCount;
        }

        @Override
        public String eventType() {
            return SNAPSHOT_COMPLETED;
        }

        @Override
        public String aggregateId() {
            return String.valueOf(snapshotId);
        }
    }

    /** 利润快照核算失败. */
    @Getter
    public static class Failed extends ProfitEvent {
        private final Long snapshotId;
        private final Long orderId;
        private final String failReason;

        @JsonCreator
        public Failed(@JsonProperty("tenantId") Long tenantId,
                      @JsonProperty("snapshotId") Long snapshotId,
                      @JsonProperty("orderId") Long orderId,
                      @JsonProperty("failReason") String failReason,
                      @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateType == null ? AT_SNAPSHOT : aggregateType);
            this.snapshotId = snapshotId;
            this.orderId = orderId;
            this.failReason = failReason;
        }

        @Override
        public String eventType() {
            return SNAPSHOT_FAILED;
        }

        @Override
        public String aggregateId() {
            return String.valueOf(snapshotId);
        }
    }

    /** 分润明细已生成. */
    @Getter
    public static class Shared extends ProfitEvent {
        private final Long snapshotId;
        private final Long orderId;
        private final BigDecimal shareTotal;
        private final Integer shareCount;

        @JsonCreator
        public Shared(@JsonProperty("tenantId") Long tenantId,
                      @JsonProperty("snapshotId") Long snapshotId,
                      @JsonProperty("orderId") Long orderId,
                      @JsonProperty("shareTotal") BigDecimal shareTotal,
                      @JsonProperty("shareCount") Integer shareCount,
                      @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateType == null ? AT_SNAPSHOT : aggregateType);
            this.snapshotId = snapshotId;
            this.orderId = orderId;
            this.shareTotal = shareTotal;
            this.shareCount = shareCount;
        }

        @Override
        public String eventType() {
            return SHARED;
        }

        @Override
        public String aggregateId() {
            return String.valueOf(snapshotId);
        }
    }
}
