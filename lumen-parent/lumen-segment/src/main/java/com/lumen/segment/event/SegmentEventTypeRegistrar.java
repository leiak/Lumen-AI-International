package com.lumen.segment.event;

import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.DomainEventTypeRegistrar;
import org.springframework.stereotype.Component;

import java.util.Map;

/** 注册多式联运段域 12 个事件类型，避免 outbox 毒丸. */
@Component
public class SegmentEventTypeRegistrar implements DomainEventTypeRegistrar {

    @Override
    public Map<String, Class<? extends DomainEvent>> registeredTypes() {
        return Map.ofEntries(
                Map.entry(SegmentEvent.CREATED, SegmentEvent.Created.class),
                Map.entry(SegmentEvent.PICKED, SegmentEvent.Picked.class),
                Map.entry(SegmentEvent.DEPARTED, SegmentEvent.Departed.class),
                Map.entry(SegmentEvent.IN_TRANSIT, SegmentEvent.InTransit.class),
                Map.entry(SegmentEvent.ARRIVED, SegmentEvent.Arrived.class),
                Map.entry(SegmentEvent.DELIVERED, SegmentEvent.Delivered.class),
                Map.entry(SegmentEvent.EXCEPTION, SegmentEvent.ExceptionRaised.class),
                Map.entry(SegmentEvent.CANCELLED, SegmentEvent.Cancelled.class),
                Map.entry(SegmentEvent.HANDOVER_ARRIVED, SegmentEvent.HandoverArrived.class),
                Map.entry(SegmentEvent.HANDOVER_LOADING, SegmentEvent.HandoverLoading.class),
                Map.entry(SegmentEvent.HANDOVER_TRANSFERRED, SegmentEvent.HandoverTransferred.class),
                Map.entry(SegmentEvent.HANDOVER_DEPARTED, SegmentEvent.HandoverDeparted.class)
        );
    }
}
