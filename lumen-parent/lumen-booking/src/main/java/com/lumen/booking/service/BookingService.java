package com.lumen.booking.service;

import com.lumen.booking.dto.BookingDtos;

/** 订舱服务. */
public interface BookingService {

    /** 按 id 查询订舱单. */
    BookingDtos.View get(Long tenantId, Long bookingId);

    /** 创建订舱单：校验委托单状态 + EP-3 + 幂等键 + 明细落库. */
    BookingDtos.View create(Long tenantId, BookingDtos.CreateRequest request);

    /** 提交外发：PENDING → APPLYING，同一 requestId 只调渠道一次. */
    BookingDtos.View submit(Long tenantId, Long bookingId);

    /** 回执接单：APPLYING → BOOKED，确认号必填. */
    BookingDtos.View acknowledge(Long tenantId, Long bookingId, String confirmNo);

    /** 舱位确认：BOOKED → CONFIRMED. */
    BookingDtos.View confirm(Long tenantId, Long bookingId);

    /** 放舱：CONFIRMED → ALLOCATED. */
    BookingDtos.View allocate(Long tenantId, Long bookingId, String allocatedSpace);

    /** 退舱：进行态 → RETURNED. */
    BookingDtos.View returned(Long tenantId, Long bookingId, String reason);

    /** 变更：CONFIRMED/ALLOCATED → AMENDED. */
    BookingDtos.View amend(Long tenantId, Long bookingId, String reason);

    /** 取消：进行态 → CANCELLED. */
    BookingDtos.View cancel(Long tenantId, Long bookingId, String reason);
}
