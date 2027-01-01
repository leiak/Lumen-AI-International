package com.lumen.booking.service;

import com.lumen.booking.dto.BookingDtos;

/** 订舱服务. */
public interface BookingService {

    /** 按 id 查询订舱单. */
    BookingDtos.View get(Long tenantId, Long bookingId);

    /**
     * 列表查询（Iteration 4.22 补口）.
     *
     * <p>此前只有 {@link #get} 与各动作方法，管理端列表页没有数据源。
     * 与询价/报价的 {@code list(tenantId, status, customerId)} 同口径：租户隔离恒定，
     * {@code status} / {@code orderId} 为可选过滤，按 id 倒序返回（后端无分页信封）。
     *
     * @param tenantId 租户（必填，隔离依据）
     * @param status   订舱状态，空白视为不过滤
     * @param orderId  来源委托单，{@code null} 视为不过滤
     */
    java.util.List<BookingDtos.View> list(Long tenantId, String status, Long orderId);

    /**
     * 门户端列表（4.60）：仅返回当前客户的订舱（经 OrderService 收集客户委托单 id 后过滤），
     * 支持可选状态过滤，id 倒序。
     */
    java.util.List<BookingDtos.View> listForCustomer(Long tenantId, Long customerId, String status);

    /** 门户端详情（4.60）：归属不符抛 CUSTOMER_MISMATCH(25012) 403. */
    BookingDtos.View getOwned(Long tenantId, Long bookingId, Long customerId);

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
