package com.lumen.booking.service;

import com.lumen.booking.dto.ContainerDtos;

/** 集装箱节点服务. */
public interface ContainerService {
    ContainerDtos.View get(Long tenantId, Long containerId);
    ContainerDtos.View create(Long tenantId, ContainerDtos.CreateRequest request);

    /** action 取 V48 的 transition_name: pick/stuff/gate_in/load/depart/discharge/deliver_out/dispatch/sign/exception. */
    ContainerDtos.View transition(Long tenantId, Long containerId, String action, String reason);
}
