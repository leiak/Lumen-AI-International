package com.lumen.booking.service.impl;

import com.lumen.booking.BookingErrorCode;
import com.lumen.booking.BookingException;
import com.lumen.booking.dto.BookingGatewayDtos.BookingAck;
import com.lumen.booking.dto.BookingGatewayDtos.BookingRequest;
import com.lumen.booking.service.BookingChannelGateway;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 渠道日志桩：返回稳定 SO 号，并可按 requestId 前缀注入拒绝/超时用于测试. */
@Slf4j
@Component
public class LoggingBookingGateway implements BookingChannelGateway {

    @Value("${booking.gateway.reject-prefix:REJECT}")
    private String rejectPrefix;

    @Value("${booking.gateway.timeout-prefix:TIMEOUT}")
    private String timeoutPrefix;

    @Override
    public BookingAck submit(BookingRequest request) {
        log.info("订舱外发(日志桩): tenant={}, booking={}, requestId={}, channel={}, carrier={}",
                request.tenantId(), request.bookingId(), request.requestId(),
                request.channel(), request.carrierId());
        String id = request.requestId() == null ? "" : request.requestId();
        if (!rejectPrefix.isBlank() && id.startsWith(rejectPrefix)) {
            return new BookingAck(false, null, "REJECTED_BY_CARRIER");
        }
        if (!timeoutPrefix.isBlank() && id.startsWith(timeoutPrefix)) {
            throw new BookingException(BookingErrorCode.GATEWAY_TIMEOUT);
        }
        return new BookingAck(true, "SO-" + id, null);
    }
}
