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
                Map.entry(BookingEvent.CANCELLED, BookingEvent.Cancelled.class)
        );
    }
}
