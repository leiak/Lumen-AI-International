package com.lumen.customs.event;

import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.DomainEventTypeRegistrar;
import org.springframework.stereotype.Component;

import java.util.Map;

/** 注册报关域 10 个事件类型，避免 outbox 毒丸. */
@Component
public class CustomsEventTypeRegistrar implements DomainEventTypeRegistrar {

    @Override
    public Map<String, Class<? extends DomainEvent>> registeredTypes() {
        return Map.ofEntries(
                Map.entry(CustomsEvent.PRE_SUBMIT, CustomsEvent.PreSubmit.class),
                Map.entry(CustomsEvent.SUBMITTED, CustomsEvent.Submitted.class),
                Map.entry(CustomsEvent.INSPECTING, CustomsEvent.Inspecting.class),
                Map.entry(CustomsEvent.RELEASED, CustomsEvent.Released.class),
                Map.entry(CustomsEvent.REJECTED, CustomsEvent.Rejected.class),
                Map.entry(CustomsEvent.INSPECTION_EXCEPTION, CustomsEvent.InspectionException.class),
                Map.entry(CustomsEvent.CLOSED, CustomsEvent.Closed.class),
                Map.entry(CustomsEvent.CANCELLED, CustomsEvent.Cancelled.class),
                Map.entry(CustomsEvent.VOIDED, CustomsEvent.Voided.class),
                Map.entry(CustomsEvent.RETURNED, CustomsEvent.Returned.class)
        );
    }
}
