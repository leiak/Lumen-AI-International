package com.lumen.procurement.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 4.51 采购合同版本与电子签 DTO. */
public final class ContractVersionDtos {

    private ContractVersionDtos() {}

    public record AmendRequest(
            @NotNull BigDecimal contractAmount,
            @NotBlank String currencyCode,
            @NotNull LocalDate validFrom,
            @NotNull LocalDate validTo,
            String terms,
            String changeReason) {}

    public record SignRequest(
            @NotBlank String signerRole,
            @NotBlank String signerName,
            String signatureRef,
            @NotBlank String expectedDigest) {}

    public record View(
            Long id,
            Long contractId,
            Integer versionNo,
            BigDecimal contractAmount,
            String currencyCode,
            LocalDate validFrom,
            LocalDate validTo,
            String terms,
            String changeReason,
            String status,
            String signingDigest,
            Integer signatureCount,
            LocalDateTime signedAt,
            LocalDateTime activatedAt,
            LocalDateTime createdAt) {}

    public record SignatureView(
            Long id,
            Long contractVersionId,
            String signerRole,
            String signerName,
            String signatureRef,
            String signedDigest,
            LocalDateTime signedAt) {}

    public record DigestView(Long contractVersionId, String digest) {}
}
