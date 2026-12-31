package com.lumen.booking.service;

import com.lumen.booking.dto.ContainerDtos;

/** 集装箱节点服务. */
public interface ContainerService {
    ContainerDtos.View get(Long tenantId, Long containerId);

    /** 4.59：按订舱列集装箱（id 倒序，新→旧）。 */
    java.util.List<ContainerDtos.View> listByBooking(Long tenantId, Long bookingId);
    ContainerDtos.View create(Long tenantId, ContainerDtos.CreateRequest request);

    /** action 取 V48 的 transition_name: pick/stuff/gate_in/load/depart/discharge/deliver_out/dispatch/sign/exception. */
    ContainerDtos.View transition(Long tenantId, Long containerId, String action, String reason);
}
