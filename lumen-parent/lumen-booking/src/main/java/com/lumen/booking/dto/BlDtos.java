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

    /**
     * 提单视图。Iteration 4.59 末尾纯追加管理端详情/列表需要的字段（不改既有顺序与语义）：
     * blType/freightTerm/originalCopies/totalPkgs/totalWeight/totalVolume/marksAndNos/cargoDesc/
     * amendFee（← blAmendFeeAmount）/releasedTo。
     */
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
            List<CargoView> cargo,
            String blType,
            String freightTerm,
            Integer originalCopies,
            BigDecimal totalPkgs,
            BigDecimal totalWeight,
            BigDecimal totalVolume,
            String marksAndNos,
            String cargoDesc,
            BigDecimal amendFee,
            String releasedTo
    ) {}

    /** 提单货物行。Iteration 4.59 末尾纯追加 pkgType/weightKg/volumeCbm/cargoValue/currencyCode。 */
    public record CargoView(
            Long id,
            String marks,
            String cargoDesc,
            BigDecimal pkgs,
            String hsCode,
            String pkgType,
            BigDecimal weightKg,
            BigDecimal volumeCbm,
            BigDecimal cargoValue,
            String currencyCode
    ) {}
}
