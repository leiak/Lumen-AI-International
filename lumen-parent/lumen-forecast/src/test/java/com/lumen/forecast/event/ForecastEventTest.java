package com.lumen.forecast.event;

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
import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 4.55 需求预测 4 个 outbox 事件键 / 注册器 / JSON 往返防毒丸. */
@DisplayName("ForecastEvent 事件族单测")
class ForecastEventTest {

    /** 与 OutboxDispatcher 读侧同口径的 Jackson mapper. */
    private static final ObjectMapper READER = new ObjectMapper()
            .setVisibility(PropertyAccessor.FIELD, JsonAutoDetect.Visibility.ANY)
            .setVisibility(PropertyAccessor.GETTER, JsonAutoDetect.Visibility.NONE)
            .setVisibility(PropertyAccessor.IS_GETTER, JsonAutoDetect.Visibility.NONE)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .registerModule(new JavaTimeModule())
            .registerModule(new SimpleModule("epoch-millis-localdatetime")
                    .addDeserializer(LocalDateTime.class, new EpochMillisLocalDateTimeDeserializer()))
            .configure(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS, false);

    @Test
    @DisplayName("4 个事件键与注册器映射逐键一类")
    void keysAndRegistrar() {
        assertThat(ForecastEvent.COMPLETED).isEqualTo("forecast.completed");
        assertThat(ForecastEvent.FAILED).isEqualTo("forecast.failed");
        assertThat(ForecastEvent.RECALIBRATED).isEqualTo("forecast.recalibrated");
        assertThat(ForecastEvent.DEMAND_ALERT).isEqualTo("demand.alert");

        Map<String, Class<? extends DomainEvent>> registered =
                new ForecastEventTypeRegistrar().registeredTypes();
        assertThat(registered).hasSize(4);
        assertThat(registered.get(ForecastEvent.COMPLETED)).isEqualTo(ForecastEvent.Completed.class);
        assertThat(registered.get(ForecastEvent.FAILED)).isEqualTo(ForecastEvent.Failed.class);
        assertThat(registered.get(ForecastEvent.RECALIBRATED)).isEqualTo(ForecastEvent.Recalibrated.class);
        assertThat(registered.get(ForecastEvent.DEMAND_ALERT)).isEqualTo(ForecastEvent.DemandAlert.class);
    }

    @Test
    @DisplayName("工厂方法返回正确的 eventType / aggregate / 字段")
    void factoriesReturnExpectedMetadata() {
        ForecastEvent.Completed completed = ForecastEvent.completed(7L, 901L, 2, 0,
                new BigDecimal("200.0000"));
        assertThat(completed.eventType()).isEqualTo(ForecastEvent.COMPLETED);
        assertThat(completed.aggregateType()).isEqualTo("FORECAST_RUN");
        assertThat(completed.aggregateId()).isEqualTo("901");
        assertThat(completed.tenantId()).isEqualTo(7L);
        assertThat(completed.getTenantId()).isEqualTo(7L);
        assertThat(completed.getRunId()).isEqualTo(901L);
        assertThat(completed.getItemCount()).isEqualTo(2);
        assertThat(completed.getAlertCount()).isZero();
        assertThat(completed.getTotalForecastQty()).isEqualByComparingTo("200");

        ForecastEvent.Failed failed = ForecastEvent.failed(7L, 901L, "boom");
        assertThat(failed.eventType()).isEqualTo(ForecastEvent.FAILED);
        assertThat(failed.aggregateType()).isEqualTo("FORECAST_RUN");
        assertThat(failed.aggregateId()).isEqualTo("901");
        assertThat(failed.getFailReason()).isEqualTo("boom");

        ForecastEvent.Recalibrated recalibrated = ForecastEvent.recalibrated(7L, 901L, 2,
                new BigDecimal("17.0940"));
        assertThat(recalibrated.eventType()).isEqualTo(ForecastEvent.RECALIBRATED);
        assertThat(recalibrated.getTenantId()).isEqualTo(7L);
        assertThat(recalibrated.getItemCount()).isEqualTo(2);
        assertThat(recalibrated.getMape()).isEqualByComparingTo("17.0940");

        ForecastEvent.DemandAlert alert = ForecastEvent.demandAlert(7L, 901L, 2,
                new BigDecimal("150.0000"), new BigDecimal("100.0000"));
        assertThat(alert.eventType()).isEqualTo(ForecastEvent.DEMAND_ALERT);
        assertThat(alert.aggregateType()).isEqualTo("FORECAST_RUN");
        assertThat(alert.aggregateId()).isEqualTo("901");
        assertThat(alert.getAlertCount()).isEqualTo(2);
        assertThat(alert.getMaxForecastQty()).isEqualByComparingTo("150");
        assertThat(alert.getThreshold()).isEqualByComparingTo("100");
    }

    @Test
    @DisplayName("Hutool 写 / Jackson 读 往返后业务字段不丢（防 outbox 毒丸）")
    void jsonRoundTripPreservesFields() throws Exception {
        ForecastEvent[] events = {
                ForecastEvent.completed(7L, 901L, 2, 1, new BigDecimal("200.0000")),
                ForecastEvent.failed(7L, 901L, "db down"),
                ForecastEvent.recalibrated(7L, 901L, 2, new BigDecimal("17.0940")),
                ForecastEvent.demandAlert(7L, 901L, 1, new BigDecimal("150.0000"), new BigDecimal("100.0000"))
        };
        for (ForecastEvent event : events) {
            String json = JSONUtil.toJsonStr(event);
            DomainEvent parsed = READER.readValue(json, event.getClass());
            assertThat(parsed).isInstanceOf(event.getClass());
            assertThat(parsed.eventType()).isEqualTo(event.eventType());
            assertThat(parsed.aggregateType()).isEqualTo(event.aggregateType());
            assertThat(parsed.aggregateId()).isEqualTo(event.aggregateId());
            assertThat(parsed.tenantId()).isEqualTo(event.tenantId());
            assertThat(parsed.getOccurredAt()).isNotNull();
            ForecastEvent back = (ForecastEvent) parsed;
            assertThat(back.getRunId()).isEqualTo(event.getRunId());
            if (event instanceof ForecastEvent.Completed c) {
                ForecastEvent.Completed b = (ForecastEvent.Completed) back;
                assertThat(b.getItemCount()).isEqualTo(c.getItemCount());
                assertThat(b.getAlertCount()).isEqualTo(c.getAlertCount());
                assertThat(b.getTotalForecastQty()).isEqualByComparingTo(c.getTotalForecastQty());
            } else if (event instanceof ForecastEvent.Failed f) {
                assertThat(((ForecastEvent.Failed) back).getFailReason()).isEqualTo(f.getFailReason());
            } else if (event instanceof ForecastEvent.Recalibrated r) {
                ForecastEvent.Recalibrated b = (ForecastEvent.Recalibrated) back;
                assertThat(b.getItemCount()).isEqualTo(r.getItemCount());
                assertThat(b.getMape()).isEqualByComparingTo(r.getMape());
            } else if (event instanceof ForecastEvent.DemandAlert a) {
                ForecastEvent.DemandAlert b = (ForecastEvent.DemandAlert) back;
                assertThat(b.getAlertCount()).isEqualTo(a.getAlertCount());
                assertThat(b.getMaxForecastQty()).isEqualByComparingTo(a.getMaxForecastQty());
                assertThat(b.getThreshold()).isEqualByComparingTo(a.getThreshold());
            }
        }
    }
}
