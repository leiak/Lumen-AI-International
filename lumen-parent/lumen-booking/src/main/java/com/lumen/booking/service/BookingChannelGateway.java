package com.lumen.booking.service;

import com.lumen.booking.dto.BookingGatewayDtos.BookingAck;
import com.lumen.booking.dto.BookingGatewayDtos.BookingRequest;

/** 订舱外发渠道端口. 本轮只有日志桩实现，不接真实 EDI/API. */
public interface BookingChannelGateway {
    BookingAck submit(BookingRequest request);
}
