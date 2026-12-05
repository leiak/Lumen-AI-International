package com.lumen.booking.event;

import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.DomainEventTypeRegistrar;
import org.springframework.stereotype.Component;

import java.util.Map;

/** 订舱域 outbox 事件类型注册；漏注册会毒丸进 DEAD_LETTER. */
@Component
public class BookingEventTypeRegistrar implements DomainEventTypeRegistrar {
    @Override
    public Map<String, Class<? extends DomainEvent>> registeredTypes() {
        return Map.ofEntries(
                Map.entry(BookingEvent.SUBMITTED, BookingEvent.Submitted.class),
                Map.entry(BookingEvent.ACKNOWLEDGED, BookingEvent.Acknowledged.class),
                Map.entry(BookingEvent.CONFIRMED, BookingEvent.Confirmed.class),
                Map.entry(BookingEvent.ALLOCATED, BookingEvent.Allocated.class),
                Map.entry(BookingEvent.RETURNED, BookingEvent.Returned.class),
                Map.entry(BookingEvent.AMENDED, BookingEvent.Amended.class),
                Map.entry(BookingEvent.CANCELLED, BookingEvent.Cancelled.class),
                Map.entry(BookingEvent.BL_PENDING_CONFIRM, BookingEvent.BlPendingConfirm.class),
                Map.entry(BookingEvent.BL_CONFIRMED, BookingEvent.BlConfirmed.class),
                Map.entry(BookingEvent.BL_RETURNED, BookingEvent.BlReturned.class),
                Map.entry(BookingEvent.BL_AMENDED, BookingEvent.BlAmended.class),
                Map.entry(BookingEvent.BL_ISSUED, BookingEvent.BlIssued.class),
                Map.entry(BookingEvent.BL_RELEASED, BookingEvent.BlReleased.class),
                Map.entry(BookingEvent.BL_TELEX_RELEASE, BookingEvent.BlTelexRelease.class),
                Map.entry(BookingEvent.BL_VOIDED, BookingEvent.BlVoided.class),
                Map.entry(BookingEvent.SI_SUBMITTED, BookingEvent.SiSubmitted.class),
                Map.entry(BookingEvent.SI_CONFIRMED, BookingEvent.SiConfirmed.class),
                Map.entry(BookingEvent.SI_REJECTED, BookingEvent.SiRejected.class),
                Map.entry(BookingEvent.SI_COMPLETED, BookingEvent.SiCompleted.class),
                Map.entry(BookingEvent.CONTAINER_PICKED, BookingEvent.ContainerPicked.class),
                Map.entry(BookingEvent.CONTAINER_STUFFED, BookingEvent.ContainerStuffed.class),
                Map.entry(BookingEvent.CONTAINER_GATED_IN, BookingEvent.ContainerGatedIn.class),
                Map.entry(BookingEvent.CONTAINER_LOADED, BookingEvent.ContainerLoaded.class),
                Map.entry(BookingEvent.CONTAINER_DEPARTED, BookingEvent.ContainerDeparted.class),
                Map.entry(BookingEvent.CONTAINER_ARRIVED, BookingEvent.ContainerArrived.class),
                Map.entry(BookingEvent.CONTAINER_DELIVERED_OUT, BookingEvent.ContainerDeliveredOut.class),
                Map.entry(BookingEvent.CONTAINER_DELIVERED, BookingEvent.ContainerDelivered.class),
                Map.entry(BookingEvent.CONTAINER_EXCEPTION, BookingEvent.ContainerException.class),
                Map.entry(BookingEvent.MILESTONE_REACHED, BookingEvent.MilestoneReached.class),
                Map.entry(BookingEvent.CUTOFF_PASSED, BookingEvent.CutoffPassed.class),
                Map.entry(BookingEvent.LOADED, BookingEvent.Loaded.class),
                Map.entry(BookingEvent.COMPLETED, BookingEvent.Completed.class),
                Map.entry(BookingEvent.IN_TRANSIT, BookingEvent.InTransit.class)
        );
    }
}
