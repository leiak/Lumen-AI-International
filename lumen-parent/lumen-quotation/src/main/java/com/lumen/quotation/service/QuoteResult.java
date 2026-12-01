package com.lumen.quotation.service;

import java.math.BigDecimal;
import java.util.List;

/** 报价计算结果（纯函数产物）. */
public record QuoteResult(
    List<QuoteLine> lines,
    BigDecimal subtotalAmount,
    BigDecimal discountAmount,
    BigDecimal totalAmount,
    BigDecimal costTotal,
    BigDecimal grossProfit,
    BigDecimal grossMarginPct,
    String rateSource,
    boolean needsApproval
) {
    /** 兼容 Task 4 的调用方：默认无需审批. */
    public QuoteResult(List<QuoteLine> lines, BigDecimal subtotalAmount, BigDecimal discountAmount,
                       BigDecimal totalAmount, BigDecimal costTotal, BigDecimal grossProfit,
                       BigDecimal grossMarginPct, String rateSource) {
        this(lines, subtotalAmount, discountAmount, totalAmount, costTotal, grossProfit,
             grossMarginPct, rateSource, false);
    }
}
