package com.lumen.handling.event;

import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.DomainEventTypeRegistrar;
import org.springframework.stereotype.Component;

import java.util.Map;

/** 注册装卸转运域 10 个事件类型，避免 outbox 毒丸. */
@Component
public class HandlingEventTypeRegistrar implements DomainEventTypeRegistrar {

    @Override
    public Map<String, Class<? extends DomainEvent>> registeredTypes() {
        return Map.ofEntries(
                Map.entry(HandlingEvent.TS_ARRIVED, HandlingEvent.TsArrived.class),
                Map.entry(HandlingEvent.TS_LOADING, HandlingEvent.TsLoading.class),
                Map.entry(HandlingEvent.TS_TRANSFERRED, HandlingEvent.TsTransferred.class),
                Map.entry(HandlingEvent.TS_DEPARTED, HandlingEvent.TsDeparted.class),
                Map.entry(HandlingEvent.TS_EXCEPTION, HandlingEvent.TsException.class),
                Map.entry(HandlingEvent.HD_STARTED, HandlingEvent.HdStarted.class),
                Map.entry(HandlingEvent.HD_COMPLETED, HandlingEvent.HdCompleted.class),
                Map.entry(HandlingEvent.HD_EXC, HandlingEvent.HdExc.class),
                Map.entry(HandlingEvent.RESOURCE_OCCUPIED, HandlingEvent.ResourceOccupied.class),
                Map.entry(HandlingEvent.RESOURCE_RELEASED, HandlingEvent.ResourceReleased.class)
        );
    }
}
