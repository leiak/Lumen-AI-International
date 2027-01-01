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

    // ---- 4.63 分润结算 ----
    public static final String SETTLEMENT_CREATED = "profit.settlement.created";
    public static final String SETTLEMENT_CONFIRMED = "profit.settlement.confirmed";
    public static final String SETTLEMENT_PAID = "profit.settlement.paid";
    public static final String SETTLEMENT_CANCELLED = "profit.settlement.cancelled";

    public static final String AT_SNAPSHOT = "PROFIT_SNAPSHOT";
    public static final String AT_COST_ITEM = "COST_ITEM";
    public static final String AT_SETTLEMENT = "PROFIT_SETTLEMENT";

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

    public static SettlementCreated settlementCreated(Long tenantId, Long settlementId, String settlementNo,
                                                      String partnerType, Long partnerId,
                                                      BigDecimal shareTotal, Integer lineCount) {
        return new SettlementCreated(tenantId, settlementId, settlementNo, partnerType, partnerId,
                shareTotal, lineCount, AT_SETTLEMENT);
    }

    public static SettlementConfirmed settlementConfirmed(Long tenantId, Long settlementId,
                                                          String settlementNo, Long confirmedBy) {
        return new SettlementConfirmed(tenantId, settlementId, settlementNo, confirmedBy, AT_SETTLEMENT);
    }

    public static SettlementPaid settlementPaid(Long tenantId, Long settlementId, String settlementNo,
                                                String paymentRef, BigDecimal shareTotal) {
        return new SettlementPaid(tenantId, settlementId, settlementNo, paymentRef, shareTotal, AT_SETTLEMENT);
    }

    public static SettlementCancelled settlementCancelled(Long tenantId, Long settlementId, String settlementNo,
                                                          String cancelReason, Long operatorId) {
        return new SettlementCancelled(tenantId, settlementId, settlementNo, cancelReason, operatorId, AT_SETTLEMENT);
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

    // ------------------------------------------------------------ 4.63 分润结算事件

    /** 结算单已创建. */
    @Getter
    public static class SettlementCreated extends ProfitEvent {
        private final Long settlementId;
        private final String settlementNo;
        private final String partnerType;
        private final Long partnerId;
        private final BigDecimal shareTotal;
        private final Integer lineCount;

        @JsonCreator
        public SettlementCreated(@JsonProperty("tenantId") Long tenantId,
                                 @JsonProperty("settlementId") Long settlementId,
                                 @JsonProperty("settlementNo") String settlementNo,
                                 @JsonProperty("partnerType") String partnerType,
                                 @JsonProperty("partnerId") Long partnerId,
                                 @JsonProperty("shareTotal") BigDecimal shareTotal,
                                 @JsonProperty("lineCount") Integer lineCount,
                                 @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateType == null ? AT_SETTLEMENT : aggregateType);
            this.settlementId = settlementId;
            this.settlementNo = settlementNo;
            this.partnerType = partnerType;
            this.partnerId = partnerId;
            this.shareTotal = shareTotal;
            this.lineCount = lineCount;
        }

        @Override
        public String eventType() {
            return SETTLEMENT_CREATED;
        }

        @Override
        public String aggregateId() {
            return String.valueOf(settlementId);
        }
    }

    /** 结算单对账确认. */
    @Getter
    public static class SettlementConfirmed extends ProfitEvent {
        private final Long settlementId;
        private final String settlementNo;
        private final Long confirmedBy;

        @JsonCreator
        public SettlementConfirmed(@JsonProperty("tenantId") Long tenantId,
                                   @JsonProperty("settlementId") Long settlementId,
                                   @JsonProperty("settlementNo") String settlementNo,
                                   @JsonProperty("confirmedBy") Long confirmedBy,
                                   @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateType == null ? AT_SETTLEMENT : aggregateType);
            this.settlementId = settlementId;
            this.settlementNo = settlementNo;
            this.confirmedBy = confirmedBy;
        }

        @Override
        public String eventType() {
            return SETTLEMENT_CONFIRMED;
        }

        @Override
        public String aggregateId() {
            return String.valueOf(settlementId);
        }
    }

    /** 结算单已付款. */
    @Getter
    public static class SettlementPaid extends ProfitEvent {
        private final Long settlementId;
        private final String settlementNo;
        private final String paymentRef;
        private final BigDecimal shareTotal;

        @JsonCreator
        public SettlementPaid(@JsonProperty("tenantId") Long tenantId,
                              @JsonProperty("settlementId") Long settlementId,
                              @JsonProperty("settlementNo") String settlementNo,
                              @JsonProperty("paymentRef") String paymentRef,
                              @JsonProperty("shareTotal") BigDecimal shareTotal,
                              @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateType == null ? AT_SETTLEMENT : aggregateType);
            this.settlementId = settlementId;
            this.settlementNo = settlementNo;
            this.paymentRef = paymentRef;
            this.shareTotal = shareTotal;
        }

        @Override
        public String eventType() {
            return SETTLEMENT_PAID;
        }

        @Override
        public String aggregateId() {
            return String.valueOf(settlementId);
        }
    }

    /** 结算单已取消（明细释放可重结算）. */
    @Getter
    public static class SettlementCancelled extends ProfitEvent {
        private final Long settlementId;
        private final String settlementNo;
        private final String cancelReason;
        private final Long operatorId;

        @JsonCreator
        public SettlementCancelled(@JsonProperty("tenantId") Long tenantId,
                                   @JsonProperty("settlementId") Long settlementId,
                                   @JsonProperty("settlementNo") String settlementNo,
                                   @JsonProperty("cancelReason") String cancelReason,
                                   @JsonProperty("operatorId") Long operatorId,
                                   @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateType == null ? AT_SETTLEMENT : aggregateType);
            this.settlementId = settlementId;
            this.settlementNo = settlementNo;
            this.cancelReason = cancelReason;
            this.operatorId = operatorId;
        }

        @Override
        public String eventType() {
            return SETTLEMENT_CANCELLED;
        }

        @Override
        public String aggregateId() {
            return String.valueOf(settlementId);
        }
    }
}
