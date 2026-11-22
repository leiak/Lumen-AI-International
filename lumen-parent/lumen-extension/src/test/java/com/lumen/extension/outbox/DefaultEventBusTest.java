package com.lumen.extension.outbox;

import com.lumen.extension.outbox.events.CountryStateChangedEvent;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

import java.lang.reflect.Constructor;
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
        // payload 是 dispatcher 唯一的还原来源 ⇒ 行字段与 payload 里的 eventId 必须一致
        assertThat(row.getPayload()).contains("\"eventId\":\"" + event.getEventId() + "\"");
        assertThat(row.getTenantId()).isEqualTo(1L);
    }

    @Test
    void class_holdsNoApplicationEventPublisher() {
        // 4.9 的核心决策: outbox 事件的唯一投递路径是 OutboxDispatcher。
        // EventBus 里不再持有 ApplicationEventPublisher ⇒ 结构上不可能直发。
        // ⚠ 断言必须**按类型**而不是按字段名 —— 按名字的话, 有人把字段改名为
        //   eventPublisher / appEventPublisher (或改用字段注入) 时本测试会照样绿,
        //   而「不持有 ApplicationEventPublisher」这个不变式已经破了。
        for (Field f : DefaultEventBus.class.getDeclaredFields()) {
            assertThat(ApplicationEventPublisher.class.isAssignableFrom(f.getType()))
                    .as("字段 %s 的类型不应是 ApplicationEventPublisher 的实现或子类型", f.getName())
                    .isFalse();
        }
        for (Constructor<?> ctor : DefaultEventBus.class.getDeclaredConstructors()) {
            for (Class<?> p : ctor.getParameterTypes()) {
                assertThat(ApplicationEventPublisher.class.isAssignableFrom(p))
                        .as("构造器 %s 不应接受 ApplicationEventPublisher", ctor)
                        .isFalse();
            }
        }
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
        // 注: 本用例是第 1 个用例的**契约复述**（第 1 个用例已用 isEqualTo(occurredAt) 更强地
        //     锁住这条）—— 保留它是为了把「next_retry_at 用 JVM 时钟」这条契约显式写出来。
        assertThat(captor.getValue().getNextRetryAt()).isBetween(before, after);
    }
}
