package com.lumen.reverse.event;

import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.DomainEventTypeRegistrar;
import org.springframework.stereotype.Component;

import java.util.Map;

/** 注册逆向物流域 12 个事件类型，避免 outbox 毒丸. */
@Component
public class ReverseEventTypeRegistrar implements DomainEventTypeRegistrar {

    @Override
    public Map<String, Class<? extends DomainEvent>> registeredTypes() {
        return Map.ofEntries(
                Map.entry(ReverseEvent.RV_REQUESTED, ReverseEvent.Requested.class),
                Map.entry(ReverseEvent.RV_APPROVED, ReverseEvent.Approved.class),
                Map.entry(ReverseEvent.RV_REJECTED, ReverseEvent.Rejected.class),
                Map.entry(ReverseEvent.RV_EXECUTING, ReverseEvent.Executing.class),
                Map.entry(ReverseEvent.RV_RECEIVED, ReverseEvent.Received.class),
                Map.entry(ReverseEvent.RV_INSPECTING, ReverseEvent.Inspecting.class),
                Map.entry(ReverseEvent.RV_PROCESSED, ReverseEvent.Processed.class),
                Map.entry(ReverseEvent.RV_RESTOCK, ReverseEvent.Restock.class),
                Map.entry(ReverseEvent.RV_REPAIR, ReverseEvent.Repair.class),
                Map.entry(ReverseEvent.RV_SCRAP, ReverseEvent.Scrap.class),
                Map.entry(ReverseEvent.RV_REFUNDED, ReverseEvent.Refunded.class),
                Map.entry(ReverseEvent.RV_CLOSED, ReverseEvent.Closed.class)
        );
    }
}
