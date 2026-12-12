package com.lumen.procurement.service;

import java.math.BigDecimal;
import java.util.List;

/** 采购入库线索端口：默认日志桩，不写 WMS 库存账. */
public interface InventoryReceiptPort {
    record ReceiptLine(String sku, BigDecimal qty, String qualityStatus) {}

    void receive(Long tenantId, Long poId, List<ReceiptLine> lines);
}
