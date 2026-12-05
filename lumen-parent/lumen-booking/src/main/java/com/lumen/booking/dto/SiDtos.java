package com.lumen.booking.dto;

import java.math.BigDecimal;

/** 补料创建/视图 DTO. */
public final class SiDtos {
    private SiDtos() {}

    public record CreateRequest(
            Long bookingId,
            BigDecimal vgmWeightKg,
            String vgmMethod,
            String vgmCertNo,
            String amsNo,
            String ensNo,
            String afrNo,
            String isrNo,
            Boolean isDangerous
    ) {}

    public record View(
            Long id,
            String siNo,
            Long bookingId,
            String siStatus,
            String vgmCertNo,
            String rejectReason,
            Boolean isDangerous
    ) {}
}
