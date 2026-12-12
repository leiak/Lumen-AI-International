package com.lumen.reverse.service;

/** 库存处置联动端口：默认日志桩，不写 WMS 库存账. */
public interface InventoryPort {
    void applyDisposition(Long tenantId, Long returnOrderId, String disposition);
}
