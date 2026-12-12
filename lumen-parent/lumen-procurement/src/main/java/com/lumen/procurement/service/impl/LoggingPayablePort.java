package com.lumen.procurement.service.impl;

import com.lumen.procurement.service.PayablePort;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/** 应付线索日志桩：不写财务账. */
@Slf4j
@Component
public class LoggingPayablePort implements PayablePort {
    @Override
    public void accrue(Long tenantId, Long poId, BigDecimal amount, String currencyCode) {
        log.info("procurement payable clue: tenantId={}, poId={}, amount={}, currency={}",
                tenantId, poId, amount, currencyCode);
    }
}
