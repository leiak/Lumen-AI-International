package com.lumen.finance.event;

import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.DomainEventTypeRegistrar;
import org.springframework.stereotype.Component;

import java.util.Map;

/** finance 域 outbox 事件注册；不注册会被 dispatcher 当毒丸推入 DEAD_LETTER. */
@Component
public class FinanceEventTypeRegistrar implements DomainEventTypeRegistrar {
    @Override
    public Map<String, Class<? extends DomainEvent>> registeredTypes() {
        return Map.of("fx.rateChanged", FxRateChangedEvent.class);
    }
}
