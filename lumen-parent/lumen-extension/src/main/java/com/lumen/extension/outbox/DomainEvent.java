package com.lumen.extension.outbox;

import java.time.LocalDateTime;
import java.util.UUID;

public abstract class DomainEvent {
    private final String eventId = UUID.randomUUID().toString();

    /**
     * 事件<b>真正发生</b>的时刻。
     *
     * <p><b>4.10 起这个字段参与往返</b>: payload 里一直有它
     * （{@code DefaultEventBus.publish} 用 Hutool 序列化, Hutool <b>不认</b> Jackson 的
     * {@code @JsonIgnore}）⇒ 格式是 <b>epoch millis</b>;
     * {@code OutboxDispatcher} 的 mapper 注册了
     * {@link EpochMillisLocalDateTimeDeserializer} ⇒ 反序列化时能还原回
     * {@link LocalDateTime}。
     *
     * <p><b>为什么之前带 {@code @JsonIgnore}</b>: Jackson 默认拒收裸时间戳
     * ({@code MismatchedInputException: raw timestamp (...) not allowed for
     * java.time.LocalDateTime}) ⇒ 在注册那个反序列化器之前去掉 {@code @JsonIgnore}
     * 会让<b>存量 outbox 行全部变成毒丸</b>。现在反序列化器已就位 ⇒ 可以安全去掉。
     *
     * <p><b>精度</b>: 写侧是 {@link LocalDateTime#now()}（纳秒）,
     * 读侧是 epoch millis（毫秒）⇒ 往返后<b>纳秒部分丢失</b>。
     * 比较时按毫秒比（{@code toInstant().toEpochMilli()}）, 不要用
     * {@link LocalDateTime#equals(Object)}。
     */
    private final LocalDateTime occurredAt = LocalDateTime.now();

    public abstract String eventType();
    public abstract String aggregateType();
    public abstract String aggregateId();
    public abstract Long tenantId();

    public String getEventId() { return eventId; }
    public LocalDateTime getOccurredAt() { return occurredAt; }
}
