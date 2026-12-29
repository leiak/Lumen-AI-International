package com.lumen.wms.event;

import cn.hutool.json.JSONUtil;
import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.EpochMillisLocalDateTimeDeserializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 4.54 库内作业 3 个 outbox 事件键 / 注册器 / JSON 往返防毒丸. */
@DisplayName("WmsOperationEvent 事件族单测")
class WmsOperationEventTest {

    /** 与 OutboxDispatcher 读侧同口径的 Jackson mapper. */
    private static final ObjectMapper READER = new ObjectMapper()
            .setVisibility(PropertyAccessor.FIELD, JsonAutoDetect.Visibility.ANY)
            .setVisibility(PropertyAccessor.GETTER, JsonAutoDetect.Visibility.NONE)
            .setVisibility(PropertyAccessor.IS_GETTER, JsonAutoDetect.Visibility.NONE)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .registerModule(new JavaTimeModule())
            .registerModule(new SimpleModule("epoch-millis-localdatetime")
                    .addDeserializer(java.time.LocalDateTime.class,
                            new EpochMillisLocalDateTimeDeserializer()))
            .configure(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS, false);

    @Test
    @DisplayName("3 个事件键与注册器映射逐键一类")
    void keysAndRegistrar() {
        assertThat(WmsOperationEvent.WAVE_COMPLETED).isEqualTo("wms.wave.completed");
        assertThat(WmsOperationEvent.MOVE_COMPLETED).isEqualTo("wms.move.completed");
        assertThat(WmsOperationEvent.COUNT_ADJUSTED).isEqualTo("wms.count.adjusted");

        Map<String, Class<? extends DomainEvent>> registered =
                new WmsOperationEventTypeRegistrar().registeredTypes();
        assertThat(registered).hasSize(3);
        assertThat(registered.get(WmsOperationEvent.WAVE_COMPLETED))
                .isEqualTo(WmsOperationEvent.WaveCompleted.class);
        assertThat(registered.get(WmsOperationEvent.MOVE_COMPLETED))
                .isEqualTo(WmsOperationEvent.MoveCompleted.class);
        assertThat(registered.get(WmsOperationEvent.COUNT_ADJUSTED))
                .isEqualTo(WmsOperationEvent.CountAdjusted.class);
    }

    @Test
    @DisplayName("工厂方法返回正确的 eventType / aggregate / 字段")
    void factoriesReturnExpectedMetadata() {
        WmsOperationEvent.WaveCompleted wave =
                WmsOperationEvent.waveCompleted(7L, 501L, 11L, 3);
        assertThat(wave.eventType()).isEqualTo(WmsOperationEvent.WAVE_COMPLETED);
        assertThat(wave.aggregateType()).isEqualTo("PICK_WAVE");
        assertThat(wave.aggregateId()).isEqualTo("501");
        assertThat(wave.tenantId()).isEqualTo(7L);
        assertThat(wave.getTenantId()).isEqualTo(7L);
        assertThat(wave.getAggregateId()).isEqualTo(501L);
        assertThat(wave.getWarehouseId()).isEqualTo(11L);
        assertThat(wave.getTaskCount()).isEqualTo(3);

        WmsOperationEvent.MoveCompleted move =
                WmsOperationEvent.moveCompleted(7L, 601L, 11L, 2, new BigDecimal("30"));
        assertThat(move.eventType()).isEqualTo(WmsOperationEvent.MOVE_COMPLETED);
        assertThat(move.aggregateType()).isEqualTo("MOVE_ORDER");
        assertThat(move.aggregateId()).isEqualTo("601");
        assertThat(move.tenantId()).isEqualTo(7L);
        assertThat(move.getLineCount()).isEqualTo(2);
        assertThat(move.getTotalQty()).isEqualByComparingTo("30");

        WmsOperationEvent.CountAdjusted count =
                WmsOperationEvent.countAdjusted(7L, 701L, 11L, 2, new BigDecimal("-2"));
        assertThat(count.eventType()).isEqualTo(WmsOperationEvent.COUNT_ADJUSTED);
        assertThat(count.aggregateType()).isEqualTo("STOCK_COUNT");
        assertThat(count.aggregateId()).isEqualTo("701");
        assertThat(count.tenantId()).isEqualTo(7L);
        assertThat(count.getDiffLineCount()).isEqualTo(2);
        assertThat(count.getTotalDiffQty()).isEqualByComparingTo("-2");
    }

    @Test
    @DisplayName("Hutool 写 / Jackson 读 往返后业务字段不丢（防 outbox 毒丸）")
    void jsonRoundTripPreservesFields() throws Exception {
        WmsOperationEvent[] events = {
                WmsOperationEvent.waveCompleted(7L, 501L, 11L, 3),
                WmsOperationEvent.moveCompleted(7L, 601L, 11L, 2, new BigDecimal("30")),
                WmsOperationEvent.countAdjusted(7L, 701L, 11L, 2, new BigDecimal("-2.5"))
        };
        for (WmsOperationEvent event : events) {
            String json = JSONUtil.toJsonStr(event);
            DomainEvent parsed = READER.readValue(json, event.getClass());
            assertThat(parsed).isInstanceOf(event.getClass());
            assertThat(parsed.eventType()).isEqualTo(event.eventType());
            assertThat(parsed.aggregateType()).isEqualTo(event.aggregateType());
            assertThat(parsed.aggregateId()).isEqualTo(event.aggregateId());
            assertThat(parsed.tenantId()).isEqualTo(event.tenantId());
            assertThat(parsed.getOccurredAt()).isNotNull();
            WmsOperationEvent back = (WmsOperationEvent) parsed;
            assertThat(back.getWarehouseId()).isEqualTo(event.getWarehouseId());
            if (event instanceof WmsOperationEvent.WaveCompleted w) {
                assertThat(((WmsOperationEvent.WaveCompleted) back).getTaskCount())
                        .isEqualTo(w.getTaskCount());
            } else if (event instanceof WmsOperationEvent.MoveCompleted m) {
                WmsOperationEvent.MoveCompleted b = (WmsOperationEvent.MoveCompleted) back;
                assertThat(b.getLineCount()).isEqualTo(m.getLineCount());
                assertThat(b.getTotalQty()).isEqualByComparingTo(m.getTotalQty());
            } else if (event instanceof WmsOperationEvent.CountAdjusted c) {
                WmsOperationEvent.CountAdjusted b = (WmsOperationEvent.CountAdjusted) back;
                assertThat(b.getDiffLineCount()).isEqualTo(c.getDiffLineCount());
                assertThat(b.getTotalDiffQty()).isEqualByComparingTo(c.getTotalDiffQty());
            }
        }
    }
}
