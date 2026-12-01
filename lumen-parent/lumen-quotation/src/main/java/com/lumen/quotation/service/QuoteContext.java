package com.lumen.quotation.service;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 报价计算输入快照. 纯值对象 —— 时间、价目、附加费全部由调用方装载后传入，
 * 计算函数不读库、不取 now()。
 */
public record QuoteContext(
    Long tenantId,
    Long customerId,
    String currencyCode,
    LocalDate etd,
    String originPort,
    String destPort,
    String containerType,
    Integer containerQty,
    BigDecimal totalQty,
    BigDecimal totalWeightKg,
    BigDecimal totalVolumeCbm,
    BigDecimal discountAmount
) {
    public BigDecimal qtyFor(String calcBasis, BigDecimal subtotalSoFar) {
        return switch (calcBasis == null ? "" : calcBasis.toUpperCase()) {
            case "CONTAINER" -> BigDecimal.valueOf(containerQty == null ? 0 : containerQty);
            case "BOX", "PIECE" -> nz(totalQty);
            case "KG" -> nz(totalWeightKg);
            case "CBM" -> nz(totalVolumeCbm);
            case "PERCENT" -> subtotalSoFar;
            default -> BigDecimal.ONE; // TICKET / 票
        };
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
