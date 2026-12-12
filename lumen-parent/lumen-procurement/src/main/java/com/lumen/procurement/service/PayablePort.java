package com.lumen.procurement.service;

import java.math.BigDecimal;

/** 采购应付线索端口：默认日志桩，不写财务账. */
public interface PayablePort {
    void accrue(Long tenantId, Long poId, BigDecimal amount, String currencyCode);
}
