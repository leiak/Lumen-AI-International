package com.lumen.profit.event;

import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.DomainEventTypeRegistrar;
import org.springframework.stereotype.Component;

import java.util.Map;

/** 注册分润与成本分摊 4 个事件类型，避免 outbox 毒丸（4.56）. */
@Component
public class ProfitEventTypeRegistrar implements DomainEventTypeRegistrar {

    @Override
    public Map<String, Class<? extends DomainEvent>> registeredTypes() {
        return Map.of(
                ProfitEvent.COST_RECORDED, ProfitEvent.CostRecorded.class,
                ProfitEvent.SNAPSHOT_COMPLETED, ProfitEvent.Completed.class,
                ProfitEvent.SNAPSHOT_FAILED, ProfitEvent.Failed.class,
                ProfitEvent.SHARED, ProfitEvent.Shared.class
        );
    }
}
