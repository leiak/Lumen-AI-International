package com.lumen.booking.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** 提单创建/视图 DTO. */
public final class BlDtos {
    private BlDtos() {}

    public record CreateRequest(
            Long bookingId,
            String blType,
            Long shipperId,
            Long consigneeId,
            Long notifyPartyId,
            String releaseType,
            String freightTerm,
            Integer originalCopies,
            String marksAndNos,
            String cargoDesc,
            BigDecimal totalPkgs,
            BigDecimal totalWeight,
            BigDecimal totalVolume,
            List<CargoRequest> cargo
    ) {}

    public record CargoRequest(
            String marks,
            String cargoDesc,
            BigDecimal pkgs,
            String pkgType,
            BigDecimal weightKg,
            BigDecimal volumeCbm,
            String hsCode,
            BigDecimal cargoValue,
            String currencyCode
    ) {}

    public record View(
            Long id,
            String blNo,
            Long bookingId,
            Long orderId,
            String blStatus,
            String releaseType,
            java.time.LocalDate issueDate,
            Boolean settlementConfirmed,
            String remark,
            List<CargoView> cargo
    ) {}

    public record CargoView(
            Long id,
            String marks,
            String cargoDesc,
            BigDecimal pkgs,
            String hsCode
    ) {}
}
