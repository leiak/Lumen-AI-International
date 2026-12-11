package com.lumen.customs.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 报关与关务域请求/视图 DTO. */
public final class CustomsDtos {
    private CustomsDtos() {}

    public record ItemRequest(
            Integer itemNo,
            String hsCode,
            String cargoNameCn,
            String cargoNameEn,
            String brand,
            String model,
            String specs,
            BigDecimal qty,
            String unit,
            BigDecimal unitPrice,
            BigDecimal totalValue,
            String currencyCode,
            String originCountry,
            String docNo
    ) {}

    public record DocumentRequest(
            String docType,
            String docNo,
            LocalDate issueDate,
            Long fileId
    ) {}

    public record CreateRequest(
            Long orderId,
            Long bookingId,
            String blNo,
            String declarationType,
            String tradeMode,
            String transportMode,
            String originCountry,
            String destCountry,
            Long declCompanyId,
            Long consignorId,
            Long consigneeId,
            BigDecimal totalDeclValue,
            String currencyCode,
            BigDecimal exchangeRate,
            String requestId,
            String remark,
            List<ItemRequest> items,
            List<DocumentRequest> documents
    ) {}

    public record ItemView(
            Integer itemNo,
            String hsCode,
            String cargoNameCn,
            BigDecimal qty,
            String unit,
            BigDecimal totalValue,
            String regulationDoc,
            String docNo,
            BigDecimal taxAmount
    ) {}

    public record View(
            Long id,
            String declarationNo,
            String customsNo,
            Long orderId,
            String declarationType,
            String declarationStatus,
            BigDecimal totalDeclValue,
            BigDecimal totalTax,
            String docStatus,
            String requestId,
            LocalDateTime declareAt,
            LocalDateTime releaseAt,
            String remark,
            List<ItemView> items
    ) {}

    public record GatewayAck(
            String customsNo,
            Boolean accepted,
            String message
    ) {}
}
