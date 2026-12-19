package com.lumen.finance.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 4.46 应付冲销/红冲 DTO。 */
public final class PayableReversalDtos {
    private PayableReversalDtos() {}

    public record View(Long id, String reversalNo, Long sourcePayableId, String direction,
                       BigDecimal amount, String currencyCode, String reason, Long operatorId,
                       LocalDateTime createdAt) {}
}
