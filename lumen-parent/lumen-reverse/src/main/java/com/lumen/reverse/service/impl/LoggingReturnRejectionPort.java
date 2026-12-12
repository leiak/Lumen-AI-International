package com.lumen.reverse.service.impl;

import com.lumen.reverse.service.ReturnRejectionPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** 拒签/退运联动默认日志桩. */
@Component
public class LoggingReturnRejectionPort implements ReturnRejectionPort {
    private static final Logger log = LoggerFactory.getLogger(LoggingReturnRejectionPort.class);

    @Override
    public void triggerReturnShipment(Long tenantId, Long requestId, Long orderId, String reason) {
        log.info("[reverse.reject] tenant={} request={} order={} reason={} (stub, no tracking event re-publish)",
                tenantId, requestId, orderId, reason);
    }
}
