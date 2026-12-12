package com.lumen.reverse.service;

/** 拒签/退关触发退运端口：默认日志桩，不重发 tracking 已占用的 exception 事件键. */
public interface ReturnRejectionPort {
    void triggerReturnShipment(Long tenantId, Long requestId, Long orderId, String reason);
}
