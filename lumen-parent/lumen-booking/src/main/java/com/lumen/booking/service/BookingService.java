package com.lumen.booking.service;

import com.lumen.booking.dto.BookingDtos;

/** 订舱服务. */
public interface BookingService {

    /** 创建订舱单：校验委托单状态 + EP-3 + 幂等键 + 明细落库. */
    BookingDtos.View create(Long tenantId, BookingDtos.CreateRequest request);
}
