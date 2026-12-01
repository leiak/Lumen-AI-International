package com.lumen.quotation.service;

import java.math.BigDecimal;

/** 报价费用项（计算产物）. */
public record QuoteLine(
    String feeType,
    String feeName,
    String feeCategory,
    String calcBasis,
    BigDecimal qty,
    BigDecimal unitPrice,
    BigDecimal amount,
    BigDecimal costAmount,
    String currencyCode,
    String rateSource,
    Long supplierId
) {}
