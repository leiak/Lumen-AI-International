package com.lumen.notification.event;

import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.DomainEventTypeRegistrar;
import org.springframework.stereotype.Component;

import java.util.Map;

/** 注册通知消息 4 个事件类型，避免 outbox 毒丸（4.57）. */
@Component
public class NotificationEventTypeRegistrar implements DomainEventTypeRegistrar {

    @Override
    public Map<String, Class<? extends DomainEvent>> registeredTypes() {
        return Map.of(
                NotificationEvent.SENT, NotificationEvent.Sent.class,
                NotificationEvent.FAILED, NotificationEvent.Failed.class,
                NotificationEvent.DEAD, NotificationEvent.Dead.class,
                NotificationEvent.READ, NotificationEvent.Read.class
        );
    }
}
