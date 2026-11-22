package com.lumen.extension.outbox;

import cn.hutool.json.JSONUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 默认的 {@link EventBus} 实现 —— <b>只写 outbox 表, 不投递事件</b>（4.9）。
 *
 * <p><b>4.9 之前</b>本类在写完 outbox 行之后会<b>当场</b>
 * {@code publisher.publishEvent(event)} 一次, 而 {@code OutboxDispatcher} 随后
 * 又会把同一行捞出来再发一次 ⇒ <b>同一个事件被消费两次</b>（产品级缺陷, 4.7 登记）。
 *
 * <p><b>4.9 起</b>直发被删掉, outbox 事件的<b>唯一</b>投递路径是
 * {@code OutboxDispatcher}: 写行 → (事务提交) → dispatcher 认领 → 消费。
 * 好处:
 * <ul>
 *   <li>不再有「直发 + dispatcher」这条双投路径 ⇒ 重复消费的<b>这一个</b>来源被消除
 *       （但投递语义仍是 <b>at-least-once</b>: 进程崩在「认领成功」与「记账完成」之间时,
 *       回收器会把行退回 PENDING 重投 ⇒ 消费方仍需幂等）;</li>
 *   <li>消费发生在<b>业务事务提交之后</b> ⇒ 业务回滚不会留下孤儿提单
 *       （4.9 之前「order 回滚了但计费提单已提交」是真实存在的重复计费路径,
 *       见 {@code BusinessEventListener#mapOrderEvent} 的说明）;</li>
 *   <li>dispatcher <b>能观察到</b>的失败 ⇒ outbox 行退回 {@code PENDING} 并退避重投
 *       （1→30s, 2→120s）, 第 3 次失败进 {@code DEAD_LETTER}
 *       （例如毒丸消息: 事件类型没注册 / payload 解析不了）。</li>
 * </ul>
 *
 * <p>{@code publish} 标 {@code MANDATORY}: 必须在调用方的事务里写行 ——
 * 「业务改了状态但事件没写进 outbox」和「事件写了但业务回滚了」两种不一致都要避免。
 */
@Slf4j
@RequiredArgsConstructor
public class DefaultEventBus implements EventBus {

    private final EventOutboxMapper outboxMapper;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(DomainEvent event) {
        EventOutbox row = new EventOutbox();
        row.setEventId(event.getEventId());
        row.setEventType(event.eventType());
        row.setAggregateType(event.aggregateType());
        row.setAggregateId(event.aggregateId());
        row.setTenantId(event.tenantId());
        row.setPayload(JSONUtil.toJsonStr(event));
        row.setStatus(OutboxStatus.PENDING.name());
        // JVM 时钟 —— 与 OutboxDispatcher 候选查询的 #{now} 同源 (4.9)
        row.setNextRetryAt(event.getOccurredAt());   // immediate dispatch
        row.setRetryCount(0);
        row.setMaxRetries(3);
        outboxMapper.insert(row);
        log.debug("Outbox row written: eventId={} type={}", event.getEventId(), event.eventType());
    }
}
