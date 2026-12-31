package com.lumen.notification.event;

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

import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 4.57 通知消息 4 个 outbox 事件键 / 注册器 / JSON 往返防毒丸. */
@DisplayName("NotificationEvent 事件族单测")
class NotificationEventTest {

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
        assertThat(NotificationEvent.SENT).isEqualTo("notification.message.sent");
        assertThat(NotificationEvent.FAILED).isEqualTo("notification.message.failed");
        assertThat(NotificationEvent.DEAD).isEqualTo("notification.message.dead");
        assertThat(NotificationEvent.READ).isEqualTo("notification.message.read");

        Map<String, Class<? extends DomainEvent>> registered =
                new NotificationEventTypeRegistrar().registeredTypes();
        assertThat(registered).hasSize(4);
        assertThat(registered.get(NotificationEvent.SENT)).isEqualTo(NotificationEvent.Sent.class);
        assertThat(registered.get(NotificationEvent.FAILED)).isEqualTo(NotificationEvent.Failed.class);
        assertThat(registered.get(NotificationEvent.DEAD)).isEqualTo(NotificationEvent.Dead.class);
        assertThat(registered.get(NotificationEvent.READ)).isEqualTo(NotificationEvent.Read.class);
    }

    @Test
    @DisplayName("工厂方法返回正确的 eventType / aggregate / 字段")
    void factoriesReturnExpectedMetadata() {
        NotificationEvent.Sent sent = NotificationEvent.sent(7L, 9501L, "EMAIL",
                "ORDER_STATUS", "alice@example.com", 601L);
        assertThat(sent.eventType()).isEqualTo(NotificationEvent.SENT);
        assertThat(sent.aggregateType()).isEqualTo("NOTIFICATION_MESSAGE");
        assertThat(sent.aggregateId()).isEqualTo("9501");
        assertThat(sent.tenantId()).isEqualTo(7L);
        assertThat(sent.getMessageId()).isEqualTo(9501L);
        assertThat(sent.getChannel()).isEqualTo("EMAIL");
        assertThat(sent.getTemplateCode()).isEqualTo("ORDER_STATUS");
        assertThat(sent.getReceiverAddr()).isEqualTo("alice@example.com");
        assertThat(sent.getReceiverUserId()).isEqualTo(601L);

        NotificationEvent.Failed failed = NotificationEvent.failed(7L, 9502L, "SMS", "EXCEPTION_ESCALATED",
                "13800001111", 602L, 1, "smtp 421 simulated");
        assertThat(failed.eventType()).isEqualTo(NotificationEvent.FAILED);
        assertThat(failed.aggregateId()).isEqualTo("9502");
        assertThat(failed.getRetryCount()).isEqualTo(1);
        assertThat(failed.getError()).contains("smtp 421");

        NotificationEvent.Dead dead = NotificationEvent.dead(7L, 9503L, "EMAIL", "QUOTATION_ISSUED",
                "bob@example.com", null, 3, "connect timeout");
        assertThat(dead.eventType()).isEqualTo(NotificationEvent.DEAD);
        assertThat(dead.getRetryCount()).isEqualTo(3);
        assertThat(dead.getReceiverUserId()).isNull();

        NotificationEvent.Read read = NotificationEvent.read(7L, 9504L, 601L);
        assertThat(read.eventType()).isEqualTo(NotificationEvent.READ);
        assertThat(read.aggregateType()).isEqualTo("NOTIFICATION_MESSAGE");
        assertThat(read.aggregateId()).isEqualTo("9504");
        assertThat(read.getReceiverUserId()).isEqualTo(601L);
    }

    @Test
    @DisplayName("Hutool 写 / Jackson 读 往返后业务字段不丢（防 outbox 毒丸）")
    void jsonRoundTripPreservesFields() throws Exception {
        NotificationEvent[] events = {
                NotificationEvent.sent(7L, 9501L, "EMAIL", "ORDER_STATUS", "alice@example.com", 601L),
                NotificationEvent.failed(7L, 9502L, "SMS", "EXCEPTION_ESCALATED", "13800001111", 602L, 1, "err"),
                NotificationEvent.dead(7L, 9503L, "EMAIL", "QUOTATION_ISSUED", "bob@example.com", null, 3, "timeout"),
                NotificationEvent.read(7L, 9504L, 601L)
        };
        for (NotificationEvent event : events) {
            String json = JSONUtil.toJsonStr(event);
            DomainEvent parsed = READER.readValue(json, event.getClass());
            assertThat(parsed).isInstanceOf(event.getClass());
            assertThat(parsed.eventType()).isEqualTo(event.eventType());
            assertThat(parsed.aggregateType()).isEqualTo("NOTIFICATION_MESSAGE");
            assertThat(parsed.aggregateId()).isEqualTo(event.aggregateId());
            assertThat(parsed.tenantId()).isEqualTo(event.tenantId());
            assertThat(parsed.getOccurredAt()).isNotNull();
            NotificationEvent back = (NotificationEvent) parsed;
            if (event instanceof NotificationEvent.Sent s) {
                NotificationEvent.Sent b = (NotificationEvent.Sent) back;
                assertThat(b.getMessageId()).isEqualTo(s.getMessageId());
                assertThat(b.getChannel()).isEqualTo(s.getChannel());
                assertThat(b.getTemplateCode()).isEqualTo(s.getTemplateCode());
                assertThat(b.getReceiverAddr()).isEqualTo(s.getReceiverAddr());
                assertThat(b.getReceiverUserId()).isEqualTo(s.getReceiverUserId());
            } else if (event instanceof NotificationEvent.Failed f) {
                NotificationEvent.Failed b = (NotificationEvent.Failed) back;
                assertThat(b.getMessageId()).isEqualTo(f.getMessageId());
                assertThat(b.getRetryCount()).isEqualTo(f.getRetryCount());
                assertThat(b.getError()).isEqualTo(f.getError());
                assertThat(b.getReceiverAddr()).isEqualTo(f.getReceiverAddr());
            } else if (event instanceof NotificationEvent.Dead d) {
                NotificationEvent.Dead b = (NotificationEvent.Dead) back;
                assertThat(b.getMessageId()).isEqualTo(d.getMessageId());
                assertThat(b.getRetryCount()).isEqualTo(d.getRetryCount());
                assertThat(b.getError()).isEqualTo(d.getError());
            } else if (event instanceof NotificationEvent.Read r) {
                NotificationEvent.Read b = (NotificationEvent.Read) back;
                assertThat(b.getMessageId()).isEqualTo(r.getMessageId());
                assertThat(b.getReceiverUserId()).isEqualTo(r.getReceiverUserId());
            }
        }
    }
}
