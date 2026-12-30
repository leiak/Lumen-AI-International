package com.lumen.profit.entity;

import lombok.Data;

import java.math.BigDecimal;

/** 委托单只读投影（4.56）：收入/分润口径所需字段. */
@Data
public class ProfitOrderRow {
    private Long id;
    private Long salesId;
    private String settlementCurrency;
    private BigDecimal lockedExchangeRate;
}
