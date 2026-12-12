package com.lumen.reverse.service.impl;

import com.lumen.reverse.service.RefundPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/** 退费联动默认日志桩：只记线索，不写财务账. */
@Component
public class LoggingRefundPort implements RefundPort {
    private static final Logger log = LoggerFactory.getLogger(LoggingRefundPort.class);

    @Override
    public void refund(Long tenantId, Long requestId, Long orderId, BigDecimal amount) {
        log.info("[reverse.refund] tenant={} request={} order={} amount={} (stub, no finance write)",
                tenantId, requestId, orderId, amount);
    }
}
