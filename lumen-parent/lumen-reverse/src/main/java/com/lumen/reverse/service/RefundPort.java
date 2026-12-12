package com.lumen.reverse.service;

import java.math.BigDecimal;

/** 退费联动端口：默认日志桩，不写财务账，真实冲销由财务模块实现. */
public interface RefundPort {
    void refund(Long tenantId, Long requestId, Long orderId, BigDecimal amount);
}
