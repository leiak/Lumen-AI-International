package com.lumen.profit.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 分润与成本分摊 DTO 容器（4.56）. */
public final class ProfitDtos {

    private ProfitDtos() {}

    /** 录入成本行请求. */
    @Data
    public static class CreateCostItemRequest {
        @NotNull
        private Long orderId;
        private Long segmentId;
        @NotBlank
        private String costType;
        @NotNull
        @DecimalMin("0.0001")
        private BigDecimal amount;
        @Size(max = 3)
        private String currencyCode;
        private BigDecimal exchangeRate;
        @Size(max = 500)
        private String remark;
    }

    /** 成本行视图. */
    @Data
    public static class CostItemVO {
        private Long id;
        private Long tenantId;
        private String costNo;
        private Long orderId;
        private Long segmentId;
        private String costType;
        private BigDecimal amount;
        private String currencyCode;
        private BigDecimal exchangeRate;
        private BigDecimal baseAmount;
        private String remark;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
    }

    /** 新建分润规则请求. */
    @Data
    public static class CreateShareRuleRequest {
        @NotBlank
        @Size(max = 64)
        private String ruleName;
        @NotBlank
        private String partnerType;
        @NotNull
        private Long partnerId;
        @NotNull
        @DecimalMin("0.000001")
        @DecimalMax("1")
        private BigDecimal shareRate;
        @Size(max = 500)
        private String remark;
    }

    /** 分润规则视图. */
    @Data
    public static class ShareRuleVO {
        private Long id;
        private Long tenantId;
        private String ruleName;
        private String partnerType;
        private Long partnerId;
        private BigDecimal shareRate;
        private String status;
        private String remark;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
    }

    /** 自定义分摊权重一项. */
    @Data
    public static class ShareWeight {
        @NotNull
        private Long segmentId;
        @NotNull
        private BigDecimal weight;
    }

    /** 新建利润快照请求. */
    @Data
    public static class CreateSnapshotRequest {
        @NotNull
        private Long orderId;
        @NotBlank
        private String basis;
        private List<ShareWeight> shares;
        @Size(max = 500)
        private String remark;
    }

    /** 段级分摊明细视图. */
    @Data
    public static class AllocationItemVO {
        private Long id;
        private Long snapshotId;
        private Long segmentId;
        private String segmentNoLabel;
        private String segmentMode;
        private BigDecimal basisValue;
        private BigDecimal ratio;
        private BigDecimal revenueAllocated;
        private BigDecimal directCost;
        private BigDecimal sharedCost;
        private BigDecimal costAllocated;
        private BigDecimal grossProfit;
    }

    /** 分润明细视图. */
    @Data
    public static class ShareItemVO {
        private Long id;
        private Long snapshotId;
        private Long ruleId;
        private String partnerType;
        private Long partnerId;
        private BigDecimal shareBase;
        private BigDecimal shareRate;
        private BigDecimal shareAmount;
    }

    /** 利润快照明细视图（列表不带明细）. */
    @Data
    public static class SnapshotVO {
        private Long id;
        private Long tenantId;
        private String snapshotNo;
        private Long orderId;
        private Integer snapshotVersion;
        private String basis;
        private String status;
        private BigDecimal revenueAmount;
        private BigDecimal costAmount;
        private BigDecimal grossProfit;
        private BigDecimal grossMarginPct;
        private BigDecimal shareTotal;
        private BigDecimal retainedProfit;
        private String currencyCode;
        private BigDecimal fxRate;
        private String basisDetail;
        private String failReason;
        private LocalDateTime computedAt;
        private String remark;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
        private List<AllocationItemVO> allocationItems;
        private List<ShareItemVO> shareItems;
    }

    // ------------------------------------------------------------------ 4.63 分润结算单

    /** 创建结算单请求（partnerType=CARRIER/SALES；snapshotIds 可选，缺省取全部 COMPLETED 快照）. */
    @Data
    public static class CreateSettlementRequest {
        private String partnerType;
        private Long partnerId;
        private List<Long> snapshotIds;
    }

    /** 登记付款请求. */
    @Data
    public static class PaySettlementRequest {
        private String paymentRef;
    }

    /** 取消结算请求. */
    @Data
    public static class CancelSettlementRequest {
        private String reason;
    }

    /** 结算明细行视图. */
    @Data
    public static class SettlementLineVO {
        private Long id;
        private Long shareItemId;
        private Long snapshotId;
        private Long orderId;
        private String snapshotNo;
        private Long ruleId;
        private String partnerType;
        private Long partnerId;
        private BigDecimal shareBase;
        private BigDecimal shareRate;
        private BigDecimal shareAmount;
        private String currencyCode;
    }

    /** 结算单视图（列表不带明细）. */
    @Data
    public static class SettlementVO {
        private Long id;
        private String settlementNo;
        private String partnerType;
        private Long partnerId;
        private Integer snapshotCount;
        private BigDecimal shareTotal;
        private String currencyCode;
        private String status;
        private LocalDateTime confirmedAt;
        private Long confirmedBy;
        private LocalDateTime paidAt;
        private String paymentRef;
        private String cancelReason;
        private String remark;
        private Long createdBy;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
        private List<SettlementLineVO> lines;
    }
}
