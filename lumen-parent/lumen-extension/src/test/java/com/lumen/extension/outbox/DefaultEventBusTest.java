package com.lumen.extension.outbox;

import com.lumen.extension.outbox.events.CountryStateChangedEvent;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.lang.reflect.Field;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class DefaultEventBusTest {

    @Test
    void publish_writesExactlyOnePendingRow() {
        EventOutboxMapper mapper = mock(EventOutboxMapper.class);
        DefaultEventBus bus = new DefaultEventBus(mapper);
        CountryStateChangedEvent event =
                new CountryStateChangedEvent(1L, 2L, "DRAFT", "ACTIVE", 1L);

        bus.publish(event);

        ArgumentCaptor<EventOutbox> captor = ArgumentCaptor.forClass(EventOutbox.class);
        verify(mapper).insert(captor.capture());
        EventOutbox row = captor.getValue();
        assertThat(row.getStatus()).isEqualTo(OutboxStatus.PENDING.name());
        assertThat(row.getRetryCount()).isZero();
        assertThat(row.getMaxRetries()).isEqualTo(3);
        assertThat(row.getEventId()).isEqualTo(event.getEventId());
        assertThat(row.getEventType()).isEqualTo("country.state_changed");
        assertThat(row.getAggregateType()).isEqualTo("SysCountry");
        assertThat(row.getAggregateId()).isEqualTo("2");
        assertThat(row.getNextRetryAt()).isEqualTo(event.getOccurredAt());
        assertThat(row.getPayload()).contains("\"countryId\":2");
    }

    @Test
    void publish_doesNotHoldApplicationEventPublisher() {
        // 4.9 的核心决策: outbox 事件的唯一投递路径是 OutboxDispatcher。
        // EventBus 里不再持有 ApplicationEventPublisher ⇒ 结构上不可能直发。
        assertThat(DefaultEventBus.class.getDeclaredFields())
                .extracting(Field::getName)
                .doesNotContain("publisher");
    }

    @Test
    void publish_usesJvmClock_forNextRetryAt() {
        EventOutboxMapper mapper = mock(EventOutboxMapper.class);
        DefaultEventBus bus = new DefaultEventBus(mapper);

        // ⚠️ before 必须在**构造事件之前**捕获 —— DomainEvent.occurredAt 是
        // 构造时赋的 final 字段, 晚于它捕获 before 会让 isBetween 直接红。
        LocalDateTime before = LocalDateTime.now();
        CountryStateChangedEvent event =
                new CountryStateChangedEvent(1L, 2L, "DRAFT", "ACTIVE", 1L);
        bus.publish(event);
        LocalDateTime after = LocalDateTime.now();

        ArgumentCaptor<EventOutbox> captor = ArgumentCaptor.forClass(EventOutbox.class);
        verify(mapper).insert(captor.capture());
        // next_retry_at 必须是 JVM 时钟 (与 dispatcher 候选查询的 #{now} 同源)
        assertThat(captor.getValue().getNextRetryAt()).isBetween(before, after);
    }
}
