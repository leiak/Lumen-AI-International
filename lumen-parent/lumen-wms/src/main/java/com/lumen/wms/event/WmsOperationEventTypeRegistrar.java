package com.lumen.wms.event;

import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.DomainEventTypeRegistrar;
import org.springframework.stereotype.Component;

import java.util.Map;

/** 注册 WMS 库内作业 3 个事件类型，避免 outbox 毒丸（4.54）. */
@Component
public class WmsOperationEventTypeRegistrar implements DomainEventTypeRegistrar {

    @Override
    public Map<String, Class<? extends DomainEvent>> registeredTypes() {
        return Map.of(
                WmsOperationEvent.WAVE_COMPLETED, WmsOperationEvent.WaveCompleted.class,
                WmsOperationEvent.MOVE_COMPLETED, WmsOperationEvent.MoveCompleted.class,
                WmsOperationEvent.COUNT_ADJUSTED, WmsOperationEvent.CountAdjusted.class
        );
    }
}
