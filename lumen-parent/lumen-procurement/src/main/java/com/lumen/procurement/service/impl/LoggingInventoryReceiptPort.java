package com.lumen.procurement.service.impl;

import com.lumen.procurement.service.InventoryReceiptPort;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;

/** 入库线索日志桩：不写 WMS 库存账. */
@Slf4j
@Component
public class LoggingInventoryReceiptPort implements InventoryReceiptPort {
    @Override
    public void receive(Long tenantId, Long poId, List<ReceiptLine> lines) {
        log.info("procurement inventory receipt clue: tenantId={}, poId={}, lines={}",
                tenantId, poId, lines == null ? 0 : lines.size());
    }
}
