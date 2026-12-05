package com.lumen.booking.dto;

import java.time.LocalDate;

/** 订舱渠道端口的请求/回执 DTO. */
public final class BookingGatewayDtos {
    private BookingGatewayDtos() {}

    public record BookingRequest(
            Long tenantId,
            Long bookingId,
            Long orderId,
            String requestId,
            String channel,
            Long carrierId,
            LocalDate etd,
            int cargoCount
    ) {}

    public record BookingAck(
            boolean accepted,
            String confirmNo,
            String errorCode
    ) {}
}
