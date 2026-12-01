package com.lumen.quotation.service;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 已装载的价目/附加费候选行. rateSource 的优先级见 {@link RateMatcher#priority(String)}.
 */
public record FeeRule(
    String feeType,
    String feeName,
    String feeCategory,
    String calcBasis,
    BigDecimal unitPrice,
    BigDecimal costUnitPrice,
    String currencyCode,
    String rateSource,
    LocalDate validFrom,
    Long supplierId
) {}
