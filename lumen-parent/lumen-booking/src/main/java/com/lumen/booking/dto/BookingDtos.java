package com.lumen.booking.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 订舱创建/视图 DTO. */
public final class BookingDtos {
    private BookingDtos() {}

    public record CreateRequest(
            Long orderId,
            Long carrierId,
            String vesselName,
            String voyageNo,
            String originPort,
            String destPort,
            LocalDate etd,
            LocalDate eta,
            LocalDateTime cutOffAt,
            LocalDateTime vgmCutOffAt,
            LocalDateTime siCutOffAt,
            LocalDateTime customsCutOffAt,
            LocalDateTime dgrCutOffAt,
            String bookingChannel,
            String contractNo,
            String requestId,
            String remark,
            List<CargoRequest> cargo
    ) {}

    public record CargoRequest(
            String containerNo,
            String sealNo,
            String containerTypeCode,
            BigDecimal qty,
            BigDecimal weightKg,
            BigDecimal volumeCbm,
            String marks,
            String cargoDesc,
            Boolean isDangerous,
            String unNo,
            String dgrNo
    ) {}

    public record View(
            Long id,
            String bookingNo,
            Long orderId,
            Long carrierId,
            String bookingStatus,
            String bookingChannel,
            String bookingConfirmNo,
            String requestId,
            LocalDate etd,
            LocalDate eta,
            String remark,
            List<CargoView> cargo
    ) {}

    public record CargoView(
            Long id,
            String containerNo,
            String containerTypeCode,
            BigDecimal qty,
            BigDecimal weightKg,
            BigDecimal volumeCbm,
            String cargoDesc,
            Boolean isDangerous,
            String unNo
    ) {}
}
