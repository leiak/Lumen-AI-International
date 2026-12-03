package com.lumen.finance.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.lumen.extension.outbox.DomainEvent;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 汇率变动事件：由手动录入与每日同步写入时发布，供报价域重算未锁定报价. */
@Getter
public class FxRateChangedEvent extends DomainEvent {
    private final Long tenantId;
    private final String fromCurrency;
    private final String toCurrency;
    private final BigDecimal rate;
    private final LocalDate rateDate;

    @JsonCreator
    public FxRateChangedEvent(@JsonProperty("tenantId") Long tenantId,
                              @JsonProperty("fromCurrency") String fromCurrency,
                              @JsonProperty("toCurrency") String toCurrency,
                              @JsonProperty("rate") BigDecimal rate,
                              @JsonProperty("rateDate") LocalDate rateDate) {
        this.tenantId = tenantId;
        this.fromCurrency = fromCurrency;
        this.toCurrency = toCurrency;
        this.rate = rate;
        this.rateDate = rateDate;
    }

    @Override public String eventType() { return "fx.rateChanged"; }
    @Override public String aggregateType() { return "EXCHANGE_RATE"; }
    @Override public String aggregateId() {
        return fromCurrency + "_" + toCurrency + "_" + rateDate;
    }
    @Override public Long tenantId() { return tenantId; }
}
