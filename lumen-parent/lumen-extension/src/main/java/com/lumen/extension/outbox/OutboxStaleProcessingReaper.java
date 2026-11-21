package com.lumen.extension.outbox;

import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;

/**
 * 回收「卡在 PROCESSING」的 outbox 行 (4.9)。
 *
 * <p><b>为什么需要它</b>: 4.9 的 dispatcher 用「条件 UPDATE 认领」把行推进到
 * {@link OutboxStatus#PROCESSING}, 然后在<b>另一个事务</b>里消费 + 记账。
 * 如果进程在这两段之间挂掉 (kill -9 / OOM / 部署滚动), 这一行就会<b>永远</b>
 * 停在 {@code PROCESSING} ⇒ 事件永远不会被投递 ⇒ 静默丢单。
 *
 * <p><b>判龄用哪只时钟</b>: {@code updated_at} 与 {@code NOW()} <b>都是 DB 时钟</b> ⇒ 同源。
 * <ul>
 *   <li>只有 {@link EventOutboxMapper#claimForProcessing(Long, Integer)} 能把行推进到 PROCESSING,
 *       而它是 raw SQL, <b>不显式写 updated_at</b> ⇒ MySQL 的
 *       {@code ON UPDATE CURRENT_TIMESTAMP} 把它刷成 DB 时钟。</li>
 *   <li>行被 insert 时 {@code updated_at} 由 {@code MyMetaObjectHandler} 填 <b>JVM</b> 时钟,
 *       但那会儿它还是 PENDING ⇒ <b>回收任务的 WHERE 永远看不到 JVM 时钟的 updated_at</b>。</li>
 * </ul>
 *
 * <p><b>⚠ 关键不变量: 回收阈值必须 &gt; dispatcher 的单次等待超时</b>
 * ({@code processing-timeout-ms} &gt; {@code dispatch-timeout-ms}) —— 否则会
 * 「一个 dispatcher <b>还在等</b>的行被回收重投」⇒ 同一个事件被投递两次。构造时校验,
 * 不满足直接抛异常 (fail fast), 不让它在运行时才炸。
 * （⚠ 这个不变量只保护「dispatcher <b>还在等</b>」的行 —— 见本类 javadoc 末尾的例外说明。）
 *
 * <p><b>两个入口 (4.9)</b>: {@link #scheduledReclaim()} 是后台轮询入口
 * (受 {@code lumen.outbox.enabled} 控制), {@link #reclaimStaleProcessing()} 是
 * 真正干活的 (可被手工调用) —— 同样是「后台按周期触发」与「真正干活的方法」拆开,
 * 后者可以随时被手工调用。
 *
 * <p><b>⚠ at-least-once 的诚实说明 (重复投递的窗口消除不掉)</b>: 认领成功、记账之前进程崩掉
 * ⇒ 回收器会把行退回 {@code PENDING} 并<b>重投</b> ⇒ <b>同一个事件可能被投递两次</b>。
 * 这是 transactional outbox 的<b>固有窗口</b>, 消除不掉 ⇒ <b>消费侧必须幂等</b>
 * (本仓库由各表的 <b>UNIQUE KEY</b> 或<b>幂等写入语义</b>承担: 例如
 * {@code t_billing_event_log} 的 {@code uk_event (tenant_id, source_event_id, deleted)}
 * (第一道防线 —— 重复投递时 insert 直接被 DuplicateKeyException 挡掉) 与
 * {@code t_billing_accrual} 的 {@code uk_accrual (tenant_id, source_event_id, business_type, deleted)};
 * 另一类消费方 (closing 的重算 / 状态转移 / 幂等 UPDATE) 则靠写入语义本身幂等)。
 * 回收器的阈值恒大于 dispatcher 的等待超时 (构造期校验 + {@link Math#ceil(double)}
 * 向上取整) ⇒ <b>不会</b>重投「dispatcher <b>还在等</b>的行」, 即那个窗口覆盖的是
 * 「进程已经死了」的情况。
 * <p><b>⚠ 但有一个例外 (4.9 round 4 起)</b>: dispatcher 的超时路径里有一种结局是
 * 「消费方<b>不理会中断、还在跑</b>」⇒ dispatcher <b>不动这一行</b>（不记成功也不记失败）
 * ⇒ 留在 {@code PROCESSING} ⇒ <b>本回收器会在判龄后把它退回 PENDING 并重投</b>
 * ⇒ 那个消费方<b>可能还在跑</b> ⇒ 与重投并发消费同一行 ⇒ 重复消费。
 * 这是 at-least-once 的固有代价, 前提是消费侧幂等 (规格 §十.2)。
 */
@Slf4j
@Component
public class OutboxStaleProcessingReaper {

    private final EventOutboxMapper outboxMapper;
    private final OutboxProperties props;
    private final TransactionTemplate txNew;

    public OutboxStaleProcessingReaper(EventOutboxMapper outboxMapper,
                                       OutboxProperties props,
                                       PlatformTransactionManager txManager) {
        if (props.getProcessingTimeoutMs() <= props.getDispatchTimeoutMs()) {
            throw new IllegalStateException(String.format(
                    "lumen.outbox.processing-timeout-ms (%d) 必须大于 dispatch-timeout-ms (%d) —— "
                    + "否则一个 dispatcher **还在等的**行会被回收重投 ⇒ 同一个事件被投递两次",
                    props.getProcessingTimeoutMs(), props.getDispatchTimeoutMs()));
        }
        this.outboxMapper = outboxMapper;
        this.props = props;
        this.txNew = new TransactionTemplate(txManager);
        this.txNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * 后台轮询入口 —— 只负责「按周期触发」, 真正的回收在
     * {@link #reclaimStaleProcessing()}。
     *
     * <p>{@code lumen.outbox.enabled=false} 时<b>只关掉后台轮询</b>, 手工调
     * {@code reclaimStaleProcessing()} 仍然有效 ⇒ 集成测试关掉后台 poller 后
     * 不会被后台任务干扰。
     */
    @Scheduled(fixedDelayString = "${lumen.outbox.reclaim-interval-ms:60000}")
    public void scheduledReclaim() {
        if (!props.isEnabled()) {
            return;
        }
        reclaimStaleProcessing();
    }

    /**
     * 真正干活的方法 —— 把判龄超时的 {@code PROCESSING} 行退回 {@code PENDING}
     * (达到 {@code max_retries} 的行直接进 {@code DEAD_LETTER}, 由
     * {@link EventOutboxMapper#reclaimStaleProcessing(LocalDateTime, int)} 的 SQL 判定)。
     *
     * <p><b>阈值必须向上取整</b>: 这里把毫秒换算成整秒时用 {@link Math#ceil(double)},
     * 因为向下取整会让「实际回收阈值(秒)」≤「dispatcher 的单次等待超时(秒)」。
     * 例如 {@code processing-timeout-ms=30500} / {@code dispatch-timeout-ms=30000}:
     * 构造校验 (比毫秒) 通过, 但向下取整会把阈值截成 <b>30 秒 == dispatch 超时</b>
     * ⇒ dispatcher <b>还在等</b>的那一行正好在 dispatch 超时点被回收重投 ⇒ <b>同一个事件被投递两次</b>。
     * 向上取整成 31 秒才能保证「回收阈值(秒) &gt; dispatch 等待超时(秒)」。
     */
    public void reclaimStaleProcessing() {
        int timeoutSeconds = (int) Math.ceil(props.getProcessingTimeoutMs() / 1000.0);
        Integer reclaimed = txNew.execute(status ->
                outboxMapper.reclaimStaleProcessing(LocalDateTime.now(), timeoutSeconds));
        if (reclaimed != null && reclaimed > 0) {
            log.warn("Reclaimed {} stale PROCESSING outbox row(s) (timeout={}ms) —— "
                    + "回收时 retry_count+1 (记一次失败, 未必是真失败 —— 任务体可能压根没跑过); "
                    + "达到 max_retries 的行直接进 DEAD_LETTER, "
                    + "其余退回 PENDING 重投。通常是进程在「认领成功」与「记账完成」之间挂掉",
                    reclaimed, props.getProcessingTimeoutMs());
        }
    }
}
