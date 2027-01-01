package com.lumen.quotation.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 报价相关 DTO 集合. */
public final class QuotationDtos {
    private QuotationDtos() {}

    /** 调用方可额外传入已装载的价目行（覆盖/补充库里的价目）. */
    public record FeeRuleRequest(
        String feeType, String feeName, String feeCategory, String calcBasis,
        BigDecimal unitPrice, BigDecimal costUnitPrice, String currencyCode,
        String rateSource, LocalDate validFrom, Long supplierId) {}

    public record CreateDraftRequest(
        Long inquiryId, String title, String currencyCode, Integer validDays,
        BigDecimal discountAmount, List<FeeRuleRequest> feeRules) {}

    public record RejectRequest(String reason) {}

    /** 4.62 试算请求：币种缺省 CNY、折扣缺省 0；feeRules 为覆盖/补充的价目行（可选）. */
    public record ComputeRequest(
        Long inquiryId, String currencyCode, BigDecimal discountAmount,
        List<FeeRuleRequest> feeRules) {}

    /** 4.62 试算费用行（不落库，无 id）. */
    public record ComputeLineView(
        String feeType, String feeName, String feeCategory, String calcBasis,
        BigDecimal qty, BigDecimal unitPrice, BigDecimal amount, BigDecimal costAmount,
        String currencyCode, String rateSource, Long supplierId) {}

    /** 4.62 试算结果（不落库）. */
    public record ComputeView(
        List<ComputeLineView> lines, BigDecimal subtotalAmount, BigDecimal discountAmount,
        BigDecimal totalAmount, BigDecimal costTotal, BigDecimal grossProfit,
        BigDecimal grossMarginPct, String rateSource, boolean needsApproval) {}

    /** 4.62 费用行手工编辑：单行（amount 由后端按 qty×unitPrice 重算）. */
    public record ItemRequest(
        String feeType, String feeName, String feeCategory, String calcBasis,
        BigDecimal qty, BigDecimal unitPrice, BigDecimal costAmount, String currencyCode) {}

    /** 4.62 费用行手工编辑：整表替换 + 折扣（discountAmount 缺省保留原折扣）. */
    public record UpdateItemsRequest(List<ItemRequest> items, BigDecimal discountAmount) {}

    public record ItemView(
        Long id, String feeType, String feeName, String feeCategory, String calcBasis,
        BigDecimal qty, BigDecimal unitPrice, BigDecimal amount, BigDecimal costAmount,
        String currencyCode, String rateSource) {}

    public record View(
        Long id, Long tenantId, String quotationNo, Long inquiryId, Long customerId,
        String quotationStatus, String approvalStatus,
        BigDecimal subtotalAmount, BigDecimal discountAmount, BigDecimal totalAmount,
        BigDecimal costTotal, BigDecimal grossProfit, BigDecimal grossMarginPct,
        String currencyCode, LocalDateTime validUntil, BigDecimal lockedFxRate,
        LocalDate lockRateDate, LocalDateTime priceLockedAt, Long convertedOrderId,
        List<ItemView> items) {}
}
