package com.lumen.procurement.event;

import com.lumen.extension.outbox.DomainEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** 12 个采购事件键必须逐键一类、逐键注册、工厂类型与键一致（4.47 起含 demandSuggested）. */
class ProcurementEventPublishTest {

    @Test
    @DisplayName("全部事件键逐键注册且工厂类型一致")
    void everyEventKeyHasItsOwnRegisteredClass() throws Exception {
        Set<String> keys = eventKeys();
        assertThat(keys).as("事件键数量").hasSize(12);

        Map<String, Class<? extends DomainEvent>> registered =
                new ProcurementEventTypeRegistrar().registeredTypes();
        assertThat(registered.keySet()).containsExactlyInAnyOrderElementsOf(keys);

        for (String key : keys) {
            if (ProcurementEvent.PU_DEMAND_SUGGESTED.equals(key)) {
                continue; // 4.47 建议事件用独立构造器（携带明细），单独断言
            }
            ProcurementEvent event = ProcurementEvent.of(key, 1L, 2L, "S", BigDecimal.TEN, "r");
            assertThat(event.eventType()).isEqualTo(key);
            assertThat(event.getClass()).isEqualTo(registered.get(key));
            assertThat(event.aggregateId()).isEqualTo("2");
            assertThat(event.tenantId()).isEqualTo(1L);
        }
    }

    @Test
    @DisplayName("4.47 demandSuggested：独立构造器 + 注册类 + 明细字段")
    void demandSuggestedRegisteredAndCarriesDetail() {
        Map<String, Class<? extends DomainEvent>> registered =
                new ProcurementEventTypeRegistrar().registeredTypes();
        assertThat(registered.get(ProcurementEvent.PU_DEMAND_SUGGESTED))
                .isEqualTo(ProcurementEvent.DemandSuggested.class);

        var event = new ProcurementEvent.DemandSuggested(1L, "DEMAND-1-SKU-SRC", "SKU",
                "SUGGESTED", "物料", BigDecimal.valueOf(5), BigDecimal.valueOf(20),
                "CNY", 7L);
        assertThat(event.eventType()).isEqualTo("pu.demandSuggested");
        assertThat(event.aggregateId()).isEqualTo("DEMAND-1-SKU-SRC");
        assertThat(event.tenantId()).isEqualTo(1L);
        assertThat(event.getSku()).isEqualTo("SKU");
        assertThat(event.getQty()).isEqualByComparingTo("5");
        assertThat(event.getAmount()).isEqualByComparingTo("100");
    }

    private static Set<String> eventKeys() throws Exception {
        return Arrays.stream(ProcurementEvent.class.getDeclaredFields())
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
