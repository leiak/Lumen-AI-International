package com.lumen.procurement.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 4.50 质量扣款单 DTO. */
public final class QualityClaimDtos {

    private QualityClaimDtos() {}

    public record CreateRequest(
            @NotNull Long poId,
            @NotBlank String sku,
            @NotNull BigDecimal penaltyRate,
            String reason) {}

    public record RejectRequest(String reason) {}

    public record View(
            Long id,
            String claimNo,
            Long poId,
            Long supplierId,
            Long payableId,
            String sku,
            String itemName,
            String qualityStatus,
            BigDecimal claimQty,
            BigDecimal unitPrice,
            BigDecimal penaltyRate,
            BigDecimal claimAmount,
            String currencyCode,
            String reason,
            String status,
            String rejectReason,
            LocalDateTime submittedAt,
            LocalDateTime approvedAt,
            LocalDateTime settledAt,
            LocalDateTime createdAt) {}
}
