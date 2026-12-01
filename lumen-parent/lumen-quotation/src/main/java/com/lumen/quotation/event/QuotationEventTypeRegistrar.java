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
        return Map.ofEntries(
            Map.entry("inquiry.assigned", InquiryAssignedEvent.class),
            Map.entry("inquiry.accepted", InquiryAcceptedEvent.class),
            Map.entry("inquiry.expired", InquiryExpiredEvent.class),
            Map.entry(QuotationEvent.SUBMITTED, QuotationEvent.class),
            Map.entry(QuotationEvent.APPROVED, QuotationEvent.class),
            Map.entry(QuotationEvent.ISSUED, QuotationEvent.class),
            Map.entry(QuotationEvent.ACCEPTED, QuotationEvent.class),
            Map.entry(QuotationEvent.REJECTED, QuotationEvent.class),
            Map.entry(QuotationEvent.EXPIRED, QuotationEvent.class),
            Map.entry(QuotationEvent.WITHDRAWN, QuotationEvent.class),
            Map.entry(QuotationEvent.VOIDED, QuotationEvent.class)
        );
    }
}
