package com.lumen.tracking.event;

import com.lumen.extension.outbox.DomainEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** 15 个事件键必须逐键一个类、逐键已注册、工厂产物类型与 key 一致. */
class TrackingEventPublishTest {

    @Test
    @DisplayName("全部事件键逐键注册且工厂类型一致")
    void everyEventKeyHasItsOwnRegisteredClass() throws Exception {
        Set<String> keys = eventKeys();
        assertThat(keys).as("事件键数量").hasSize(15);

        Map<String, Class<? extends DomainEvent>> registered =
                new TrackingEventTypeRegistrar().registeredTypes();
        assertThat(registered.keySet()).containsExactlyInAnyOrderElementsOf(keys);

        for (String key : keys) {
            TrackingEvent event = TrackingEvent.of(key, 1L, 2L, 3L, "M-04", "reason");
            assertThat(event.eventType()).as("工厂产物 eventType").isEqualTo(key);
            assertThat(event.getClass()).as("工厂产物类型与注册类").isEqualTo(registered.get(key));
            assertThat(event.aggregateId()).isEqualTo("2");
            assertThat(event.tenantId()).isEqualTo(1L);
        }
    }

    private static Set<String> eventKeys() throws Exception {
        return Arrays.stream(TrackingEvent.class.getDeclaredFields())
                .filter(f -> Modifier.isPublic(f.getModifiers())
                        && Modifier.isStatic(f.getModifiers())
                        && Modifier.isFinal(f.getModifiers())
                        && f.getType() == String.class)
                .map(f -> {
                    try {
                        return (String) f.get(null);
                    } catch (IllegalAccessException e) {
                        throw new IllegalStateException(e);
                    }
                })
                .collect(Collectors.toSet());
    }
}
