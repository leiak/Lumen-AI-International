package com.lumen.extension.outbox;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateTimeDeserializer;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * 能吃 <b>epoch millis</b> 的 {@link LocalDateTime} 反序列化器 (4.10)。
 *
 * <p><b>为什么需要它</b>: outbox 的 payload 是 {@code DefaultEventBus.publish} 用
 * <b>Hutool</b> 的 {@code JSONUtil.toJsonStr(event)} 写的 ⇒ {@code occurredAt} 在
 * payload 里<b>一直是 epoch millis</b>（Hutool 不认 Jackson 的 {@code @JsonIgnore},
 * 所以这个字段一直都在 payload 里, 只是 Jackson 读的时候跳过了它）。
 * 而 Jackson 自带的 {@code LocalDateTimeDeserializer} <b>拒收裸时间戳</b>:
 * {@code MismatchedInputException: raw timestamp (...) not allowed for
 * java.time.LocalDateTime: need additional information such as an offset or time-zone}
 * ⇒ 不注册它, {@code DomainEvent.occurredAt} 一旦参与反序列化,
 * <b>存量 outbox 行会全部变成毒丸</b>。
 *
 * <p><b>只接管数字 token</b>: {@link JsonToken#VALUE_NUMBER_INT} /
 * {@link JsonToken#VALUE_NUMBER_FLOAT} ⇒ epoch millis;
 * 其余 token（ISO 串、带偏移量的串等）<b>委托</b>给 {@code JavaTimeModule} 自带的
 * {@link LocalDateTimeDeserializer} ⇒ 既有行为完全不变。
 *
 * <p>⚠ <b>{@link JsonToken#VALUE_NULL} 不走上面那两条</b>: Jackson 对 null 值
 * 会问「null 该取什么」⇒ 走 {@code getNullValue} ⇒ 默认给 {@code null} ⇒
 * {@code occurredAt} 被置成 {@code null}（4.9 是保留 {@code now()}）⇒ 而
 * {@code t_sla_event.occurred_at} 是 {@code NOT NULL} ⇒ 插入失败 ⇒ 该行重试后
 * 进 {@code DEAD_LETTER}。Hutool <b>不会</b>写出 null（只有<b>手写</b>的 payload
 * 才会这样）⇒ 生产上碰不到; 但既然这里逐 token 列了行为, 就一并写明。
 *
 * <p><b>时区</b>: 写侧是 {@link LocalDateTime#now()}（系统默认时区的墙上时间）,
 * 这里用 {@link ZoneId#systemDefault()} 还原。
 * <p>⚠ <b>「往返后墙上时间一致」的前提是写侧与读侧的系统默认时区相同</b>:
 * 同一进程内成立; 但<b>多实例部署且各机器的时区不同</b> ⇒ 墙上时间会<b>整体平移</b>
 * （换算出的<b>瞬间本身仍然正确</b> —— epoch millis 记的是绝对时刻, 与时区无关）。
 *
 * <p><b>⚠️ 注册顺序是承重的</b>: 必须注册在 {@code JavaTimeModule} <b>之后</b> ——
 * 实测(4.10) 顺序对调会退回 {@code MismatchedInputException}。
 */
public class EpochMillisLocalDateTimeDeserializer extends StdDeserializer<LocalDateTime> {

    /**
     * JavaTimeModule 自带的默认实现 —— 只在非数字 token 时委托给它。
     *
     * <p>⚠ 用的是 {@link LocalDateTimeDeserializer#INSTANCE} 而不是
     * {@code new LocalDateTimeDeserializer()}: Jackson 2.15.4 里那个<b>无参构造器是
     * {@code protected}</b> ⇒ 编译不过; 而 {@code INSTANCE} <b>正是</b>
     * {@code JavaTimeModule} 自己注册的那一个
     * （{@code JavaTimeModule} 的字节码里是
     * {@code getstatic LocalDateTimeDeserializer.INSTANCE}）⇒ 行为完全一致。
     */
    private static final LocalDateTimeDeserializer delegate = LocalDateTimeDeserializer.INSTANCE;

    public EpochMillisLocalDateTimeDeserializer() {
        super(LocalDateTime.class);
    }

    @Override
    public LocalDateTime deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
        if (p.hasToken(JsonToken.VALUE_NUMBER_INT) || p.hasToken(JsonToken.VALUE_NUMBER_FLOAT)) {
            long epochMilli = p.getValueAsLong();
            return LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMilli), ZoneId.systemDefault());
        }
        return delegate.deserialize(p, ctxt);
    }
}
