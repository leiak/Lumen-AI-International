package com.lumen.forecast.event;

import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.DomainEventTypeRegistrar;
import org.springframework.stereotype.Component;

import java.util.Map;

/** 注册需求预测 4 个事件类型，避免 outbox 毒丸（4.55）. */
@Component
public class ForecastEventTypeRegistrar implements DomainEventTypeRegistrar {

    @Override
    public Map<String, Class<? extends DomainEvent>> registeredTypes() {
        return Map.of(
                ForecastEvent.COMPLETED, ForecastEvent.Completed.class,
                ForecastEvent.FAILED, ForecastEvent.Failed.class,
                ForecastEvent.RECALIBRATED, ForecastEvent.Recalibrated.class,
                ForecastEvent.DEMAND_ALERT, ForecastEvent.DemandAlert.class
        );
    }
}
