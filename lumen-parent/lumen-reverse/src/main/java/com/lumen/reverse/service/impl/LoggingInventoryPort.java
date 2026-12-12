package com.lumen.reverse.service.impl;

import com.lumen.reverse.service.InventoryPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** 库存处置联动默认日志桩：只记线索，不写库存账. */
@Component
public class LoggingInventoryPort implements InventoryPort {
    private static final Logger log = LoggerFactory.getLogger(LoggingInventoryPort.class);

    @Override
    public void applyDisposition(Long tenantId, Long returnOrderId, String disposition) {
        log.info("[reverse.inventory] tenant={} order={} disposition={} (stub, no WMS write)",
                tenantId, returnOrderId, disposition);
    }
}
