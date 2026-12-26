package com.lumen.procurement.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 4.52 采购询比价与多轮报价 DTO. */
public final class RfqDtos {

    private RfqDtos() {}

    public record ItemRequest(
            @NotBlank String sku,
            String itemName,
            @NotNull BigDecimal qty,
            String uom) {}

    public record CreateRequest(
            @NotBlank String title,
            Long prId,
            String currencyCode,
            LocalDateTime deadline,
            String remark,
            @NotEmpty List<@Valid ItemRequest> items,
            @NotEmpty List<Long> supplierIds) {}

    public record QuoteItemRequest(
            @NotBlank String sku,
            @NotNull BigDecimal unitPrice) {}

    public record SubmitQuoteRequest(
            @NotNull Long supplierId,
            Integer leadDays,
            LocalDate validUntil,
            String remark,
            @NotEmpty List<@Valid QuoteItemRequest> items) {}

    public record AwardRequest(@NotNull Long quoteId) {}

    public record CancelRequest(String reason) {}

    public record ItemView(
            Long id,
            String sku,
            String itemName,
            BigDecimal qty,
            String uom) {}

    public record QuoteItemView(
            Long id,
            String sku,
            String itemName,
            BigDecimal qty,
            BigDecimal unitPrice,
            BigDecimal amount,
            String uom) {}

    public record QuoteView(
            Long id,
            Long rfqId,
            Integer roundNo,
            Long supplierId,
            BigDecimal totalAmount,
            String currencyCode,
            Integer leadDays,
            LocalDate validUntil,
            String quoteStatus,
            Integer revision,
            String remark,
            LocalDateTime submittedAt,
            List<QuoteItemView> items) {}

    public record View(
            Long id,
            String rfqNo,
            String title,
            Long prId,
            String currencyCode,
            Integer currentRound,
            LocalDateTime deadline,
            String rfqStatus,
            Long awardedQuoteId,
            Long awardedSupplierId,
            BigDecimal awardedAmount,
            Long poId,
            String cancelReason,
            String remark,
            LocalDateTime createdAt,
            List<ItemView> items,
            List<Long> supplierIds) {}

    public record CompareRow(
            Integer rank,
            Long quoteId,
            Long supplierId,
            BigDecimal totalAmount,
            Integer leadDays,
            LocalDate validUntil,
            String quoteStatus,
            Integer revision) {}

    public record CompareView(
            Long rfqId,
            Integer roundNo,
            List<CompareRow> rows) {}
}
