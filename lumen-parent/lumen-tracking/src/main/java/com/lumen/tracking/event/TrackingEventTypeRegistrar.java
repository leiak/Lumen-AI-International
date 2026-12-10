package com.lumen.tracking.event;

import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.DomainEventTypeRegistrar;
import org.springframework.stereotype.Component;

import java.util.Map;

/** 注册跟踪域 15 个事件类型，避免 outbox 毒丸. */
@Component
public class TrackingEventTypeRegistrar implements DomainEventTypeRegistrar {

    @Override
    public Map<String, Class<? extends DomainEvent>> registeredTypes() {
        return Map.ofEntries(
                Map.entry(TrackingEvent.NORMALIZED, TrackingEvent.Normalized.class),
                Map.entry(TrackingEvent.PUBLISHED, TrackingEvent.Published.class),
                Map.entry(TrackingEvent.DISCARDED, TrackingEvent.Discarded.class),
                Map.entry(TrackingEvent.MILESTONE_REACHED, TrackingEvent.MilestoneReached.class),
                Map.entry(TrackingEvent.EXCEPTION_CREATED, TrackingEvent.ExceptionCreated.class),
                Map.entry(TrackingEvent.EXCEPTION_ASSIGNED, TrackingEvent.ExceptionAssigned.class),
                Map.entry(TrackingEvent.EXCEPTION_ESCALATED, TrackingEvent.ExceptionEscalated.class),
                Map.entry(TrackingEvent.EXCEPTION_TICKETED, TrackingEvent.ExceptionTicketed.class),
                Map.entry(TrackingEvent.EXCEPTION_RESOLVED, TrackingEvent.ExceptionResolved.class),
                Map.entry(TrackingEvent.EXCEPTION_CLOSED, TrackingEvent.ExceptionClosed.class),
                Map.entry(TrackingEvent.EXCEPTION_REOPENED, TrackingEvent.ExceptionReopened.class),
                Map.entry(TrackingEvent.ETA_GENERATED, TrackingEvent.EtaGenerated.class),
                Map.entry(TrackingEvent.ETA_UPDATED, TrackingEvent.EtaUpdated.class),
                Map.entry(TrackingEvent.ETA_STALE, TrackingEvent.EtaStale.class),
                Map.entry(TrackingEvent.ETA_CONFIRMED, TrackingEvent.EtaConfirmed.class)
        );
    }
}
