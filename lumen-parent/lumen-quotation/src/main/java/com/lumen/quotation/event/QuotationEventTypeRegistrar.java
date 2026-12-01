package com.lumen.quotation.event;

import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.DomainEventTypeRegistrar;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 询价报价域 outbox 事件类型注册.
 *
 * <p>未注册的事件会被 OutboxDispatcher 当毒丸推入 DEAD_LETTER (4.6 踩过) ——
 * Task 6 补齐报价事件时必须同步在此登记。
 */
@Component
public class QuotationEventTypeRegistrar implements DomainEventTypeRegistrar {
    @Override
    public Map<String, Class<? extends DomainEvent>> registeredTypes() {
        return Map.of(
            "inquiry.assigned", InquiryAssignedEvent.class,
            "inquiry.accepted", InquiryAcceptedEvent.class,
            "inquiry.expired", InquiryExpiredEvent.class
        );
    }
}
