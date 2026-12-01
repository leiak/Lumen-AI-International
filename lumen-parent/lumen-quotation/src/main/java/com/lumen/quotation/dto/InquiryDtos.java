package com.lumen.quotation.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 询价相关 DTO 集合 (record 写法与订单切片一致). */
public final class InquiryDtos {
    private InquiryDtos() {}

    public record CargoRequest(
        String cargoNameCn, String cargoNameEn, String hsCode, String pkgType,
        BigDecimal qty, String unit, BigDecimal weightKg, BigDecimal volumeCbm,
        BigDecimal lengthCm, BigDecimal widthCm, BigDecimal heightCm,
        Boolean stackable, BigDecimal cargoValue, String currencyCode, String remark) {}

    public record CreateRequest(
        String type, Long customerId, String contactName, String contactPhone, String source,
        String originPort, String destPort, String tradeDirection, String incoterms, String serviceType,
        LocalDate etd, LocalDate eta, LocalDate cargoReadyDate, Integer transitDays,
        BigDecimal totalQty, BigDecimal totalWeightKg, BigDecimal totalVolumeCbm,
        Integer containerQty, String containerType,
        Boolean insuranceFlag, Boolean customsFlag, Boolean truckingFlag, Boolean deliveryFlag,
        Boolean warehouseFlag, Boolean packingFlag, String specialRequirement,
        Boolean urgentFlag, String remark, List<CargoRequest> cargo) {}

    public record View(
        Long id, Long tenantId, String inquiryNo, String inquiryStatus, Long customerId,
        String contactName, String contactPhone, String originPort, String destPort,
        LocalDate etd, LocalDate cargoReadyDate, Boolean urgentFlag,
        LocalDateTime slaDueAt, LocalDateTime respondedAt,
        Long assignedSalesId, Long acceptedQuotationId, Long convertedOrderId,
        String remark, List<CargoView> cargo) {}

    public record CargoView(
        Long id, String cargoNameCn, String cargoNameEn, String hsCode, String pkgType,
        BigDecimal qty, String unit, BigDecimal weightKg, BigDecimal volumeCbm,
        BigDecimal cargoValue, String currencyCode, String remark) {}
}
