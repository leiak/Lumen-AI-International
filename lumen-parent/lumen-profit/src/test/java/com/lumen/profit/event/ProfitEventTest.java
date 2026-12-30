package com.lumen.profit.event;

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

/** 4.56 分润与成本分摊 4 个 outbox 事件键 / 注册器 / JSON 往返防毒丸. */
@DisplayName("ProfitEvent 事件族单测")
class ProfitEventTest {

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
        assertThat(ProfitEvent.COST_RECORDED).isEqualTo("profit.cost.recorded");
        assertThat(ProfitEvent.SNAPSHOT_COMPLETED).isEqualTo("profit.snapshot.completed");
        assertThat(ProfitEvent.SNAPSHOT_FAILED).isEqualTo("profit.snapshot.failed");
        assertThat(ProfitEvent.SHARED).isEqualTo("profit.shared");

        Map<String, Class<? extends DomainEvent>> registered =
                new ProfitEventTypeRegistrar().registeredTypes();
        assertThat(registered).hasSize(4);
        assertThat(registered.get(ProfitEvent.COST_RECORDED)).isEqualTo(ProfitEvent.CostRecorded.class);
        assertThat(registered.get(ProfitEvent.SNAPSHOT_COMPLETED)).isEqualTo(ProfitEvent.Completed.class);
        assertThat(registered.get(ProfitEvent.SNAPSHOT_FAILED)).isEqualTo(ProfitEvent.Failed.class);
        assertThat(registered.get(ProfitEvent.SHARED)).isEqualTo(ProfitEvent.Shared.class);
    }

    @Test
    @DisplayName("工厂方法返回正确的 eventType / aggregate / 字段")
    void factoriesReturnExpectedMetadata() {
        ProfitEvent.CostRecorded cost = ProfitEvent.costRecorded(7L, 811L, 801L, 901L,
                "FREIGHT", new BigDecimal("720.5000"));
        assertThat(cost.eventType()).isEqualTo(ProfitEvent.COST_RECORDED);
        assertThat(cost.aggregateType()).isEqualTo("COST_ITEM");
        assertThat(cost.aggregateId()).isEqualTo("811");
        assertThat(cost.tenantId()).isEqualTo(7L);
        assertThat(cost.getCostItemId()).isEqualTo(811L);
        assertThat(cost.getOrderId()).isEqualTo(801L);
        assertThat(cost.getSegmentId()).isEqualTo(901L);
        assertThat(cost.getCostType()).isEqualTo("FREIGHT");
        assertThat(cost.getBaseAmount()).isEqualByComparingTo("720.5000");

        ProfitEvent.Completed completed = ProfitEvent.completed(7L, 9501L, 8001L,
                new BigDecimal("1000.0000"), new BigDecimal("400.0000"),
                new BigDecimal("600.0000"), new BigDecimal("180.0000"), 2);
        assertThat(completed.eventType()).isEqualTo(ProfitEvent.SNAPSHOT_COMPLETED);
        assertThat(completed.aggregateType()).isEqualTo("PROFIT_SNAPSHOT");
        assertThat(completed.aggregateId()).isEqualTo("9501");
        assertThat(completed.getSnapshotId()).isEqualTo(9501L);
        assertThat(completed.getOrderId()).isEqualTo(8001L);
        assertThat(completed.getRevenueAmount()).isEqualByComparingTo("1000.0000");
        assertThat(completed.getCostAmount()).isEqualByComparingTo("400.0000");
        assertThat(completed.getGrossProfit()).isEqualByComparingTo("600.0000");
        assertThat(completed.getShareTotal()).isEqualByComparingTo("180.0000");
        assertThat(completed.getItemCount()).isEqualTo(2);

        ProfitEvent.Failed failed = ProfitEvent.failed(7L, 9501L, 8001L, "boom");
        assertThat(failed.eventType()).isEqualTo(ProfitEvent.SNAPSHOT_FAILED);
        assertThat(failed.aggregateType()).isEqualTo("PROFIT_SNAPSHOT");
        assertThat(failed.aggregateId()).isEqualTo("9501");
        assertThat(failed.getFailReason()).isEqualTo("boom");

        ProfitEvent.Shared shared = ProfitEvent.shared(7L, 9501L, 8001L,
                new BigDecimal("180.0000"), 2);
        assertThat(shared.eventType()).isEqualTo(ProfitEvent.SHARED);
        assertThat(shared.aggregateType()).isEqualTo("PROFIT_SNAPSHOT");
        assertThat(shared.aggregateId()).isEqualTo("9501");
        assertThat(shared.getShareTotal()).isEqualByComparingTo("180.0000");
        assertThat(shared.getShareCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("Hutool 写 / Jackson 读 往返后业务字段不丢（防 outbox 毒丸）")
    void jsonRoundTripPreservesFields() throws Exception {
        ProfitEvent[] events = {
                ProfitEvent.costRecorded(7L, 811L, 801L, 901L, "FREIGHT", new BigDecimal("720.5000")),
                ProfitEvent.completed(7L, 9501L, 8001L, new BigDecimal("1000.0000"),
                        new BigDecimal("400.0000"), new BigDecimal("600.0000"),
                        new BigDecimal("180.0000"), 2),
                ProfitEvent.failed(7L, 9501L, 8001L, "db down"),
                ProfitEvent.shared(7L, 9501L, 8001L, new BigDecimal("180.0000"), 2)
        };
        for (ProfitEvent event : events) {
            String json = JSONUtil.toJsonStr(event);
            DomainEvent parsed = READER.readValue(json, event.getClass());
            assertThat(parsed).isInstanceOf(event.getClass());
            assertThat(parsed.eventType()).isEqualTo(event.eventType());
            assertThat(parsed.aggregateType()).isEqualTo(event.aggregateType());
            assertThat(parsed.aggregateId()).isEqualTo(event.aggregateId());
            assertThat(parsed.tenantId()).isEqualTo(event.tenantId());
            assertThat(parsed.getOccurredAt()).isNotNull();
            ProfitEvent back = (ProfitEvent) parsed;
            if (event instanceof ProfitEvent.CostRecorded c) {
                ProfitEvent.CostRecorded b = (ProfitEvent.CostRecorded) back;
                assertThat(b.getCostItemId()).isEqualTo(c.getCostItemId());
                assertThat(b.getOrderId()).isEqualTo(c.getOrderId());
                assertThat(b.getSegmentId()).isEqualTo(c.getSegmentId());
                assertThat(b.getCostType()).isEqualTo(c.getCostType());
                assertThat(b.getBaseAmount()).isEqualByComparingTo(c.getBaseAmount());
            } else if (event instanceof ProfitEvent.Completed c) {
                ProfitEvent.Completed b = (ProfitEvent.Completed) back;
                assertThat(b.getSnapshotId()).isEqualTo(c.getSnapshotId());
                assertThat(b.getOrderId()).isEqualTo(c.getOrderId());
                assertThat(b.getRevenueAmount()).isEqualByComparingTo(c.getRevenueAmount());
                assertThat(b.getCostAmount()).isEqualByComparingTo(c.getCostAmount());
                assertThat(b.getGrossProfit()).isEqualByComparingTo(c.getGrossProfit());
                assertThat(b.getShareTotal()).isEqualByComparingTo(c.getShareTotal());
                assertThat(b.getItemCount()).isEqualTo(c.getItemCount());
            } else if (event instanceof ProfitEvent.Failed f) {
                assertThat(((ProfitEvent.Failed) back).getFailReason()).isEqualTo(f.getFailReason());
            } else if (event instanceof ProfitEvent.Shared s) {
                ProfitEvent.Shared b = (ProfitEvent.Shared) back;
                assertThat(b.getShareTotal()).isEqualByComparingTo(s.getShareTotal());
                assertThat(b.getShareCount()).isEqualTo(s.getShareCount());
            }
        }
    }
}
