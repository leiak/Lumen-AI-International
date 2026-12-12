package com.lumen.reverse.event;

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

/** 12 个逆向物流事件键必须逐键一类、逐键注册、工厂类型与键一致. */
class ReverseEventPublishTest {

    @Test
    @DisplayName("全部事件键逐键注册且工厂类型一致")
    void everyEventKeyHasItsOwnRegisteredClass() throws Exception {
        Set<String> keys = eventKeys();
        assertThat(keys).as("事件键数量").hasSize(12);

        Map<String, Class<? extends DomainEvent>> registered =
                new ReverseEventTypeRegistrar().registeredTypes();
        assertThat(registered.keySet()).containsExactlyInAnyOrderElementsOf(keys);

        for (String key : keys) {
            ReverseEvent event = ReverseEvent.of(key, 1L, 2L, 3L, "reason");
            assertThat(event.eventType()).isEqualTo(key);
            assertThat(event.getClass()).isEqualTo(registered.get(key));
            assertThat(event.aggregateId()).isEqualTo("2");
            assertThat(event.tenantId()).isEqualTo(1L);
        }
    }

    private static Set<String> eventKeys() throws Exception {
        return Arrays.stream(ReverseEvent.class.getDeclaredFields())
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
