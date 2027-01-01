package com.lumen.profit.event;

import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.DomainEventTypeRegistrar;
import org.springframework.stereotype.Component;

import java.util.Map;

/** 注册分润与成本分摊 8 个事件类型，避免 outbox 毒丸（4.56 + 4.63）. */
@Component
public class ProfitEventTypeRegistrar implements DomainEventTypeRegistrar {

    @Override
    public Map<String, Class<? extends DomainEvent>> registeredTypes() {
        return Map.of(
                ProfitEvent.COST_RECORDED, ProfitEvent.CostRecorded.class,
                ProfitEvent.SNAPSHOT_COMPLETED, ProfitEvent.Completed.class,
                ProfitEvent.SNAPSHOT_FAILED, ProfitEvent.Failed.class,
                ProfitEvent.SHARED, ProfitEvent.Shared.class,
                ProfitEvent.SETTLEMENT_CREATED, ProfitEvent.SettlementCreated.class,
                ProfitEvent.SETTLEMENT_CONFIRMED, ProfitEvent.SettlementConfirmed.class,
                ProfitEvent.SETTLEMENT_PAID, ProfitEvent.SettlementPaid.class,
                ProfitEvent.SETTLEMENT_CANCELLED, ProfitEvent.SettlementCancelled.class
        );
    }
}
