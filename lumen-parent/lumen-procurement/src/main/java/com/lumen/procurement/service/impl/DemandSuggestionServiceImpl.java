package com.lumen.procurement.service.impl;

import com.lumen.extension.outbox.EventBus;
import com.lumen.procurement.ProcurementErrorCode;
import com.lumen.procurement.ProcurementException;
import com.lumen.procurement.event.ProcurementEvent;
import com.lumen.procurement.service.DemandSuggestionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/** 4.47 需求预测建议事件源实现。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DemandSuggestionServiceImpl implements DemandSuggestionService {

    private final EventBus eventBus;

    @Override
    @Transactional
    public SuggestionView suggest(Long tenantId, String sku, BigDecimal qty, BigDecimal unitPrice,
                                  String currencyCode, String sourceRef, Long requestedBy) {
        if (tenantId == null || sku == null || sku.isBlank() || qty == null || qty.signum() <= 0
                || unitPrice == null || unitPrice.signum() < 0
                || sourceRef == null || sourceRef.isBlank() || requestedBy == null) {
            throw new ProcurementException(ProcurementErrorCode.PARAM_INVALID);
        }
        String normalizedSku = sku.trim();
        String normalizedRef = sourceRef.trim();
        String requestId = "DEMAND-" + tenantId + "-" + normalizedSku + "-" + normalizedRef;
        String currency = currencyCode == null || currencyCode.isBlank() ? "CNY" : currencyCode.trim();

        eventBus.publish(new ProcurementEvent.DemandSuggested(
                tenantId, requestId, normalizedSku, "SUGGESTED", normalizedSku,
                qty, unitPrice, currency, requestedBy));
        log.info("suggest: 发布需求建议 tenant={} sku={} qty={} requestId={}",
                tenantId, normalizedSku, qty, requestId);
        return new SuggestionView(requestId, normalizedSku, qty, unitPrice, currency, normalizedRef);
    }
}
