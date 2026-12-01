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
