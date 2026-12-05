package com.lumen.booking.event;

import com.lumen.extension.outbox.DomainEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 订舱域 33 个事件键必须一键一类、全部注册、工厂可构造. */
class BookingEventPublishTest {

    @Test
    @DisplayName("33 个事件键全部有唯一子类并注册")
    void allEventTypesRegistered() throws Exception {
        Map<String, Class<? extends DomainEvent>> registered =
                new BookingEventTypeRegistrar().registeredTypes();
        assertThat(registered).hasSize(33);

        for (String type : eventTypes()) {
            Class<? extends DomainEvent> clazz = registered.get(type);
            assertThat(clazz).as("事件 %s 必须注册", type).isNotNull();
            BookingEvent event = BookingEvent.of(type, 1L, 2L, 3L, "reason");
            assertThat(event.eventType()).isEqualTo(type);
            assertThat(event.getClass()).isEqualTo(clazz);
        }
    }

    private static java.util.List<String> eventTypes() throws Exception {
        return Arrays.stream(BookingEvent.class.getDeclaredFields())
                .filter(f -> Modifier.isPublic(f.getModifiers())
                        && Modifier.isStatic(f.getModifiers())
                        && Modifier.isFinal(f.getModifiers())
                        && f.getType() == String.class)
                .map(BookingEventPublishTest::valueOf)
                .toList();
    }

    private static String valueOf(Field field) {
        try {
            return (String) field.get(null);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }
}
