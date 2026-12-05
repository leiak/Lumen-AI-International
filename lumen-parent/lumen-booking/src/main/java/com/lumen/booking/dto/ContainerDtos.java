package com.lumen.booking.dto;

import java.time.LocalDate;

/** 集装箱登记/视图 DTO. */
public final class ContainerDtos {
    private ContainerDtos() {}

    public record CreateRequest(
            Long bookingId,
            String containerNo,
            Long blId,
            String containerTypeCode,
            String sealNo,
            Long carrierId,
            String vesselName,
            String voyageNo,
            LocalDate etd,
            LocalDate eta
    ) {}

    public record View(
            Long id,
            String containerNo,
            Long bookingId,
            Long blId,
            String currentStatus,
            String sealNo
    ) {}
}
