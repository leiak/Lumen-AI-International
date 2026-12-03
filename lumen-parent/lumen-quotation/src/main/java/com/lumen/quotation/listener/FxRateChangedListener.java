package com.lumen.quotation.listener;

import com.lumen.finance.event.FxRateChangedEvent;
import com.lumen.quotation.service.QuotationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** 汇率变动 → 重算未锁定报价（SENT 及之后由 service 按状态挡掉）. */
@Slf4j
@Component
@RequiredArgsConstructor
public class FxRateChangedListener {
    private final QuotationService quotationService;

    @EventListener
    public void onRateChanged(FxRateChangedEvent event) {
        int changed = quotationService.recalculateByCurrency(
            event.getFromCurrency(), event.getToCurrency());
        log.info("fx.rateChanged {}->{}: recalculated {} unlocked quotations",
            event.getFromCurrency(), event.getToCurrency(), changed);
    }
}
