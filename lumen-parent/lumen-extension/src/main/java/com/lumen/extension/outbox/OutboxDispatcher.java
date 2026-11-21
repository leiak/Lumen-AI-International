package com.lumen.extension.outbox;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.lumen.extension.outbox.events.CountryEditApprovedEvent;
import com.lumen.extension.outbox.events.CountryEditRejectedEvent;
import com.lumen.extension.outbox.events.CountryEditSubmittedEvent;
import com.lumen.extension.outbox.events.CountryStateChangedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.lang.reflect.UndeclaredThrowableException;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 轮询 outbox 表, 把到期的事件重新发布给 Spring 的
 * {@link ApplicationEventPublisher}, 让 {@code @EventListener} 消费端收到。
 *
 * <p><b>4.9 的三段式</b>（取代 4.8 的「一个大事务里 for 循环」）:
 * <ol>
 *   <li><b>选候选</b> —— {@link EventOutboxMapper#selectPendingBatch}: 不加锁,
 *       只挑出 {@code status='PENDING' AND next_retry_at <= now AND deleted = 0} 的行。</li>
 *   <li><b>认领</b> —— {@link EventOutboxMapper#claimForProcessing}: 条件 UPDATE
 *       ({@code WHERE status='PENDING' AND deleted = 0}), {@code rowsAffected==1} 才算认领到手。
 *       <b>这就是「同一行只会被一个 dispatcher 处理」的保证</b>。</li>
 *   <li><b>消费 + 记账</b> —— 认领成功的行被推进到 {@code PROCESSING}, 消费在
 *       <b>另一个线程</b>（{@code outboxExecutor}）+ <b>另一个事务</b>里跑, 成功标
 *       {@code DONE}, 失败记一次并退回 {@code PENDING}（带退避）或 {@code DEAD_LETTER}。</li>
 * </ol>
 *
 * <p><b>为什么要把消费放到另一个线程 + 另一个事务</b>: 4.8 的 dispatcher 在
 * 「一个大事务」里 for 循环消费, 消费方抛异常会把整批的状态更新一起回滚
 * ⇒ 一条坏事件能拖垮整批; 而且消费方自己的事务边界被 dispatcher 的事务包住,
 * 没法独立提交。4.9 改成: 认领单独提交（消费期间行处于 PROCESSING, 别的 dispatcher 抢不走 —— 只有回收器在判龄超时后才会把它退回 PENDING, 而回收阈值恒大于本类的等待超时）,
 * 消费在独立事务里跑, 记账也独立提交 ⇒ 三段互不牵连。
 *
 * <p><b>状态迁移</b>:
 * <ul>
 *   <li>成功 → {@code DONE}</li>
 *   <li>失败且未达 maxRetries → {@code PENDING} + 退避
 *       (1→30s, 2→120s, ≥3→600s) 写在 {@code nextRetryAt}</li>
 *   <li>失败且达到 maxRetries → {@code DEAD_LETTER}</li>
 * </ul>
 *
 * <p><b>时钟</b>: {@code next_retry_at} 的写侧（{@code DefaultEventBus.publish} 的
 * {@code event.getOccurredAt()} 与本类的退避计算）和读侧（候选查询的 {@code #{now}}）
 * <b>都是 JVM 时钟</b> ⇒ 同源, 不受应用机与 DB 机时钟漂移影响。
 *
 * <p><b>JSON 反序列化</b>: 用 Jackson（不是 Hutool）—— 事件类是不可变的
 * （Lombok {@code @Getter}, 没有 setter, 字段全是 {@code private final}）。
 * Hutool 的 {@code JSONUtil.toBean} 依赖 JavaBean 约定（<b>无参构造器 + setter</b>）,
 * 对这些只有 {@code @JsonCreator} 构造器的事件类<b>根本造不出对象</b> ——
 * 实测直接抛 {@code cn.hutool.core.convert.ConvertException}。
 * Jackson 走 {@code @JsonCreator} 的<b>构造器参数绑定</b>还原业务字段;
 * {@code Visibility.ANY} 只负责 {@code DomainEvent.eventId} 这类
 * <b>没有构造器参数</b>的 final 字段（用反射写入）。
 *
 * <p><b>⚠ {@code DomainEvent.occurredAt} 在反序列化时会被重新生成</b>:
 * {@code DomainEvent.occurredAt} 带 {@code @JsonIgnore} ⇒ 不进 payload ⇒
 * dispatcher 反序列化出的事件, 它的 {@code occurredAt} 是<b>反序列化那一刻</b>,
 * 不是事件真正发生的时刻。
 * 4.9 删掉直发之后, outbox 事件<b>唯一</b>的投递路径是本类 ⇒ listener 拿到的
 * {@code occurredAt} 一律是<b>派发时刻</b>。
 * <p>影响面: {@code DeliveryExceptionStateChangedEventListener} 用
 * {@code e.getOccurredAt()} 写 {@code t_sla_event.occurred_at}, 而
 * {@code EscalationServiceImpl.resolveStart()} <b>正是拿它当 SLA 计时起点</b>
 * ⇒ SLA 计时基准比真实发生时刻晚「一个 poll 周期(2s) + 队列积压」。
 * <p><b>本轮只记录、不修</b>: 修它要改 payload 格式（{@code occurredAt} 往返）,
 * 而 {@code t_event_outbox} 的<b>存量行</b> payload 是 Hutool 写的 epoch millis,
 * Jackson 默认拒收裸时间戳给 {@code LocalDateTime}
 * ({@code MismatchedInputException: raw timestamp ... not allowed for java.time.LocalDateTime})
 * ⇒ 改格式会让存量行全部变成毒丸 ⇒ 有丢事件的风险。
 * ⇒ 登记为 4.10 的第一优先项。
 *
 * <p><b>重试次数</b>: 一行最多被尝试 {@code maxRetries} <b>总</b>次
 * （首次 + ({@code maxRetries}-1) 次重试）。第 {@code maxRetries} 次失败后转
 * {@code DEAD_LETTER}。
 */
@Slf4j
@Component
public class OutboxDispatcher {

    /**
     * outbox 事件专用的 Jackson mapper。
     *
     * <p>业务字段靠各事件类 {@code @JsonCreator} 的<b>构造器参数绑定</b>还原;
     * 字段可见性放宽到 {@code ANY} 是为了让 {@code DomainEvent.eventId} 这类
     * <b>没有构造器参数</b>的 final 字段能被反射写入（不靠 setter）。
     */
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .setVisibility(PropertyAccessor.FIELD, JsonAutoDetect.Visibility.ANY)
            .setVisibility(PropertyAccessor.GETTER, JsonAutoDetect.Visibility.NONE)
            .setVisibility(PropertyAccessor.IS_GETTER, JsonAutoDetect.Visibility.NONE)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            // 注册 JavaTimeModule 才能反序列化 LocalDateTime。
            // WRITE_DATES_AS_TIMESTAMPS=false 让 LocalDateTime 以 ISO 字符串写入;
            // Reader 会把 epoch millis (Long) 也当成 LocalDateTime 处理, 与
            // DefaultEventBus 用 Hutool 写出的 payload 兼容。
            .registerModule(new JavaTimeModule())
            .configure(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS, false);

    /**
     * lumen-extension 自带的核心事件类型 (sys_country)。
     * 做成硬编码 map（而不是 {@link DomainEventTypeRegistrar} bean）以避免
     * 自引用的 {@code @Component}, 同时让 country 事件一眼可见。
     * 下游模块用自己的 {@link DomainEventTypeRegistrar} bean 注册自己的类型 ——
     * 见 {@code lumen-dispatch/event/DispatchEventTypeRegistrar.java}。
     */
    private static final Map<String, Class<? extends DomainEvent>> CORE_EVENT_TYPES = Map.of(
            "country.state_changed",   CountryStateChangedEvent.class,
            "country.edit_submitted",  CountryEditSubmittedEvent.class,
            "country.edit_approved",   CountryEditApprovedEvent.class,
            "country.edit_rejected",   CountryEditRejectedEvent.class
    );

    private final EventOutboxMapper outboxMapper;
    private final ApplicationEventPublisher publisher;
    private final OutboxProperties props;
    private final List<DomainEventTypeRegistrar> eventTypeRegistrars;
    private final ThreadPoolTaskExecutor outboxExecutor;
    private final TransactionTemplate txNew;

    public OutboxDispatcher(EventOutboxMapper outboxMapper,
                            ApplicationEventPublisher publisher,
                            OutboxProperties props,
                            List<DomainEventTypeRegistrar> eventTypeRegistrars,
                            @Qualifier("outboxExecutor") ThreadPoolTaskExecutor outboxExecutor,
                            PlatformTransactionManager txManager) {
        this.outboxMapper = outboxMapper;
        this.publisher = publisher;
        this.props = props;
        this.eventTypeRegistrars = eventTypeRegistrars;
        this.outboxExecutor = outboxExecutor;
        this.txNew = new TransactionTemplate(txManager);
        this.txNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * 每批的合并视图: 核心类型 + 上下文里每一个 {@link DomainEventTypeRegistrar} bean。
     * 每次派发都重新构建, 这样运行期新增的 registrar bean（例如测试里加的）
     * 下一批就生效。
     *
     * <p><b>每批只构建一次</b>（不再每行构建一次）。
     */
    private Map<String, Class<? extends DomainEvent>> resolveEventTypeMap() {
        Map<String, Class<? extends DomainEvent>> merged = new HashMap<>(CORE_EVENT_TYPES);
        for (DomainEventTypeRegistrar r : eventTypeRegistrars) {
            merged.putAll(r.registeredTypes());
        }
        return merged;
    }

    /**
     * 后台轮询入口 —— 只负责「按周期触发」, 真正的投递在 {@link #dispatch()}。
     *
     * <p>拆成两个方法的唯一理由: {@code lumen.outbox.enabled=false} 时<b>只关掉后台轮询</b>,
     * 手工调 {@code dispatch()} 仍然有效 ⇒ 集成测试<b>可以</b>关掉后台 poller,
     * 自己做确定性的派发。
     */
    @Scheduled(fixedDelayString = "${lumen.outbox.poll-interval-ms:2000}")
    public void scheduledDispatch() {
        if (!props.isEnabled()) {
            return;
        }
        dispatch();
    }

    /**
     * 派发一批到期的事件（4.9 三段式）。
     *
     * <p><b>本方法自己不开事务</b>: 三段各自用 {@code REQUIRES_NEW} 的
     * {@link TransactionTemplate}, 互不牵连:
     * <ul>
     *   <li>选候选 —— 独立事务（只是一条 SELECT, 但要有确定的可见性快照）</li>
     *   <li>认领 —— 独立事务（必须立刻提交, 否则消费期间行还是 PENDING, 会被别人抢）</li>
     *   <li>消费 —— 独立事务（消费方自己的边界, 失败只回滚消费方）</li>
     *   <li>记账 —— 独立事务（标 DONE / 记失败）</li>
     * </ul>
     *
     * <p><b>窗口化提交</b>: 在飞任务数上限 = 线程池的 <b>core</b> 线程数,
     * <b>只有腾出空位才认领下一行</b> ⇒ 没轮到的候选行保持 {@code PENDING}
     * （不会被误记成失败, 也不会被反复 claim/release 打数据库）。
     * 取 core 而不是 max 是因为 {@code ThreadPoolExecutor.execute()} 在
     * 「队列没满」时<b>不涨池</b> ⇒ 生产配置 (core=2 / max=8 / queue=200) 的
     * <b>有效并发度是 2</b>。
     */
    public void dispatch() {
        LocalDateTime now = LocalDateTime.now();
        List<EventOutbox> candidates = txNew.execute(status ->
                outboxMapper.selectPendingBatch(props.getBatchSize(), now));
        if (candidates == null || candidates.isEmpty()) {
            return;
        }
        // 每批只构建一次类型表（原来每行构建一次）
        Map<String, Class<? extends DomainEvent>> typeMap = resolveEventTypeMap();

        // 在飞任务数上限 = 线程池的 **core** 线程数。
        // ThreadPoolExecutor 在「队列没满」时**不会**涨到 max ⇒ 有效并发度 = core。
        int maxInflight = Math.max(1,
                outboxExecutor.getThreadPoolExecutor().getCorePoolSize());
        long timeoutNanos = TimeUnit.MILLISECONDS.toNanos(props.getDispatchTimeoutMs());
        long deadlineNanos = System.nanoTime() + timeoutNanos;

        Deque<Claimed> inflight = new ArrayDeque<>();
        int next = 0;
        while (true) {
            // ① 补满窗口 —— **只有腾出空位才认领下一行**
            //    ⇒ 没轮到的候选行保持 PENDING, 不会被误记, 也不会被反复 claim/release。
            while (inflight.size() < maxInflight && next < candidates.size()) {
                Claimed c = claimAndSubmit(candidates.get(next++), typeMap);
                if (c != null) {
                    inflight.addLast(c);
                }
            }
            if (inflight.isEmpty()) {
                return;
            }
            // ② 等任意一个出结果并记账
            if (!awaitAndAccount(inflight, deadlineNanos, timeoutNanos)) {
                // 预算耗尽 —— 在飞任务已按超时处理, 剩下的候选行保持 PENDING
                return;
            }
        }
    }

    /**
     * 认领一行 + 提交消费任务。
     *
     * @return 认领并提交成功返回 {@link Claimed}; 认领失败（被别人抢走）/ 毒丸消息 /
     *         executor 拒收 ⇒ 返回 {@code null}（内部已完成相应记账）。
     */
    private Claimed claimAndSubmit(EventOutbox row,
                                   Map<String, Class<? extends DomainEvent>> typeMap) {
        Integer affected = txNew.execute(status ->
                outboxMapper.claimForProcessing(row.getId()));
        if (affected == null || affected != 1) {
            // 已经被别的 dispatcher 抢走了 —— 跳过, 不碰这一行
            return null;
        }
        DomainEvent event;
        try {
            event = parseEvent(row, typeMap);
        } catch (Exception ex) {
            // 毒丸消息: 事件类型没注册 / payload 解析不了 ⇒ 不进消费阶段, 直接记失败
            bookkeepFailure(row, ex);
            return null;
        }
        AtomicReference<TaskState> state = new AtomicReference<>(TaskState.QUEUED);
        try {
            Future<?> future = outboxExecutor.getThreadPoolExecutor().submit((Runnable) () -> {
                // 只有抢到 QUEUED -> RUNNING 的线程才消费 ——
                // dispatcher 已在超时路径把状态改成 CANCELLED ⇒ 这里直接返回, 一次都没消费。
                if (!state.compareAndSet(TaskState.QUEUED, TaskState.RUNNING)) {
                    return;
                }
                txNew.executeWithoutResult(s -> publisher.publishEvent(event));
            });
            return new Claimed(row, future, state, System.nanoTime());
        } catch (RejectedExecutionException rex) {
            log.warn("Outbox executor rejected task: eventId={}", row.getEventId(), rex);
            // 任务一次都没跑 ⇒ **不算一次消费失败**, 原样退回 PENDING
            releaseWithoutAttempt(row, "executor rejected the task: " + rex.getMessage());
            return null;
        }
    }

    /**
     * 等在飞任务里**任意一个**出结果, 并立刻记账。
     *
     * @param deadlineNanos 整批的墙钟上限（{@code System.nanoTime()} 基准）
     * @param timeoutNanos  单行的等待上限
     * @return true = 有进展（继续循环）; false = 预算耗尽（在飞任务已全部按超时处理）
     */
    private boolean awaitAndAccount(Deque<Claimed> inflight, long deadlineNanos, long timeoutNanos) {
        long remaining = deadlineNanos - System.nanoTime();
        if (remaining <= 0) {
            expireAll(inflight);
            return false;
        }
        for (Iterator<Claimed> it = inflight.iterator(); it.hasNext(); ) {
            Claimed c = it.next();
            // 每行的等待上限 = 「从它提交那一刻起算的 timeout」与「整批的墙钟上限」
            // 取更早的那个 ⇒ 后提交的行不会因为排队而拿到更少的等待时间,
            // 但整批的总墙钟仍受 dispatchTimeoutMs 约束。
            long rowDeadline = Math.min(deadlineNanos, c.submitNanos() + timeoutNanos);
            long wait = rowDeadline - System.nanoTime();
            if (wait <= 0) {
                continue;
            }
            try {
                c.future().get(wait, TimeUnit.NANOSECONDS);
                it.remove();
                bookkeepSuccess(c.row());
                return true;
            } catch (TimeoutException te) {
                // 这个还没完 —— 换下一个试试; 预算还剩就继续等
                remaining = deadlineNanos - System.nanoTime();
                if (remaining <= 0) {
                    break;
                }
            } catch (ExecutionException ee) {
                it.remove();
                bookkeepFailure(c.row(), ee.getCause() == null ? ee : ee.getCause());
                return true;
            } catch (InterruptedException ie) {
                it.remove();
                Thread.currentThread().interrupt();
                bookkeepFailure(c.row(), ie);
                return true;
            } catch (CancellationException ce) {
                it.remove();
                releaseWithoutAttempt(c.row(), "task was cancelled before it started");
                return true;
            }
        }
        expireAll(inflight);
        return false;
    }

    /** 预算耗尽 —— 把在飞任务全部按超时处理。 */
    private void expireAll(Deque<Claimed> inflight) {
        for (Claimed c : inflight) {
            expire(c);
        }
        inflight.clear();
    }

    /**
     * 单个任务超时 —— 分两种情况:
     * <ul>
     *   <li><b>一次都没跑</b>（还排在队列里）⇒ <b>不算一次消费失败</b>,
     *       把行原样退回 PENDING（{@code retry_count} 不变）;</li>
     *   <li><b>已经在跑</b> ⇒ 取消（中断）它并照常记一次失败。</li>
     * </ul>
     */
    private void expire(Claimed c) {
        // 刚好在超时边界跑完的 —— 按正常结果记账, **不要**当成超时
        // (当成超时 ⇒「消费成功了却被记失败」⇒ 事件重投 ⇒ 重复消费)
        if (c.future().isDone()) {
            accountCompleted(c);
            return;
        }
        c.future().cancel(true);
        if (c.state().compareAndSet(TaskState.QUEUED, TaskState.CANCELLED)) {
            // 任务一次都没跑 ⇒ 不算一次尝试, 原样退回 PENDING
            releaseWithoutAttempt(c.row(),
                    "dispatch budget exhausted before the consumer started");
            return;
        }
        bookkeepFailure(c.row(), new TimeoutException(
                "Outbox dispatch timeout after " + props.getDispatchTimeoutMs() + "ms"));
    }

    /** 任务已完成 —— 按结果记账（成功 ⇒ DONE, 异常 ⇒ 记一次失败）。 */
    private void accountCompleted(Claimed c) {
        try {
            c.future().get();
            bookkeepSuccess(c.row());
        } catch (ExecutionException ee) {
            bookkeepFailure(c.row(), ee.getCause() == null ? ee : ee.getCause());
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            bookkeepFailure(c.row(), ie);
        } catch (CancellationException ce) {
            releaseWithoutAttempt(c.row(), "task was cancelled before it started");
        }
    }

    /**
     * 「一次都没跑」的行退回 PENDING —— <b>不增加 retry_count</b>。
     *
     * <p>{@code markFailed} 的 SQL 是 {@code SET retry_count = #{retryCount}}（显式赋值）,
     * 所以传<b>原值</b>就等于「不改计数」⇒ 不会因为「排不上队」把事件推进死信。
     *
     * <p>退避用 {@code backoffSeconds(retryCount + 1)}（不递增计数, 但退避阶梯照走）——
     * 池被占满时行会每隔 30s / 120s / 600s 重试一次, 而不是**立刻**被重新选中
     * ⇒ 不会变成「每 2s 轮询一次、每次都把一批行认领了又退回去」的热循环。
     */
    private void releaseWithoutAttempt(EventOutbox row, String reason) {
        int retryCount = row.getRetryCount() == null ? 0 : row.getRetryCount();
        LocalDateTime nextRetryAt = LocalDateTime.now()
                .plusSeconds(backoffSeconds(retryCount + 1));
        log.warn("Outbox row released without attempt: eventId={} id={} —— {}",
                row.getEventId(), row.getId(), reason);
        Integer affected = txNew.execute(s -> outboxMapper.markFailed(
                row.getId(), OutboxStatus.PENDING.name(), retryCount,
                truncate(reason, 1000), nextRetryAt));
        if (affected != null && affected == 0) {
            // 行已被回收或软删 ⇒ 本次记账作废
            log.warn("Outbox row already moved away before release: eventId={} id={}",
                    row.getEventId(), row.getId());
        }
    }

    /** 消费成功 → 标 DONE。 */
    private void bookkeepSuccess(EventOutbox row) {
        LocalDateTime processedAt = LocalDateTime.now();
        Integer affected = txNew.execute(s -> outboxMapper.markDone(row.getId(), processedAt));
        if (affected != null && affected == 0) {
            // 行已被回收（退回 PENDING 并被别的 dispatcher 重新认领）或已软删
            // ⇒ 本次记账作废。**不要**当成成功, 也**不要**再记一次失败（会重复记账）。
            log.warn("Outbox row already moved away before markDone: eventId={} id={} —— "
                    + "行已被回收或软删, 本次记账作废", row.getEventId(), row.getId());
            return;
        }
        log.debug("Outbox row dispatched: eventId={} type={}", row.getEventId(), row.getEventType());
    }

    /**
     * 消费失败 → 记一次失败。
     *
     * <p>退避表（{@code next_retry_at} 用 <b>JVM 时钟</b>）: 1→30s, 2→120s, ≥3→600s。
     * {@code retryCount + 1 >= maxRetries} ⇒ {@code DEAD_LETTER}（终态）,
     * 否则退回 {@code PENDING} 等下一轮。
     */
    private void bookkeepFailure(EventOutbox row, Throwable cause) {
        Throwable root = unwrap(cause);
        int retryCount = (row.getRetryCount() == null ? 0 : row.getRetryCount()) + 1;
        int maxRetries = (row.getMaxRetries() == null ? 3 : row.getMaxRetries());
        boolean dead = retryCount >= maxRetries;
        String status = dead ? OutboxStatus.DEAD_LETTER.name() : OutboxStatus.PENDING.name();
        LocalDateTime nextRetryAt = LocalDateTime.now().plusSeconds(backoffSeconds(retryCount));
        String lastError = truncate(root.getMessage(), 1000);
        log.warn("Outbox dispatch failed: eventId={} retryCount={} status={}",
                row.getEventId(), retryCount, status, root);
        Integer affected = txNew.execute(s -> outboxMapper.markFailed(
                row.getId(), status, retryCount, lastError, nextRetryAt));
        if (affected != null && affected == 0) {
            // 同 bookkeepSuccess: 行已被回收或软删 ⇒ 本次记账作废,
            // **不要**再调第二次 markFailed（会重复记账）。
            log.warn("Outbox row already moved away before markFailed: eventId={} id={} —— "
                    + "行已被回收或软删, 本次记账作废", row.getEventId(), row.getId());
        }
    }

    /**
     * Spring 的 {@code @EventListener} 适配器
     * ({@code ApplicationListenerMethodAdapter}) 在反射调用 listener 方法时的行为:
     * <ul>
     *   <li>listener 抛 {@link RuntimeException} ⇒ <b>原样</b>抛出;</li>
     *   <li>listener 抛<b>受检异常</b> ⇒ 包成 {@link UndeclaredThrowableException}。</li>
     * </ul>
     * （Spring 6.1.6 的字节码: 目标异常 {@code instanceof RuntimeException} ⇒ 直接
     * {@code athrow}; 否则 {@code new UndeclaredThrowableException(target, msg)}。）
     * 多播器 {@code SimpleApplicationEventMulticaster} 在<b>没有</b>配置 ErrorHandler 时
     * 不捕获任何异常 ⇒ 异常原样冒泡给 {@code publishEvent} 的调用方。
     *
     * <p>这里把受检异常的那层包装拆开, 让 {@code last_error} 里存的是真正的业务异常信息。
     */
    private static Throwable unwrap(Throwable t) {
        if (t instanceof UndeclaredThrowableException ute && ute.getCause() != null) {
            return ute.getCause();
        }
        return t;
    }

    private DomainEvent parseEvent(EventOutbox row,
                                   Map<String, Class<? extends DomainEvent>> typeMap)
            throws Exception {
        String type = row.getEventType();
        Class<? extends DomainEvent> targetClass = typeMap.get(type);
        if (targetClass == null) {
            // Truly unknown type → poison message → retry → DEAD_LETTER
            throw new IllegalArgumentException("Unknown event type: " + type);
        }
        return MAPPER.readValue(row.getPayload(), targetClass);
    }

    private long backoffSeconds(int retryCount) {
        return switch (retryCount) {
            case 1 -> 30L;
            case 2 -> 120L;
            default -> 600L;
        };
    }

    private String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }

    /**
     * 任务状态 —— 用来区分「一次都没跑」与「跑了但失败」。
     *
     * <p>CAS 转移只有两条: {@code QUEUED -> RUNNING}（任务体做）、
     * {@code QUEUED -> CANCELLED}（dispatcher 的超时路径做）。
     * 两边只有一个能赢 ⇒ 不会出现「既没跑又记了失败」, 也不会「跑了却当成没跑」。
     */
    private enum TaskState { QUEUED, RUNNING, CANCELLED }

    /**
     * 一行已认领的任务: 行本身 + 消费任务的 Future + 原子状态 + 提交时刻。
     *
     * @param submitNanos 提交时刻（{@code System.nanoTime()}）—— 用来算「这一行的等待上限」,
     *                    与「整批的墙钟上限」取更早的那个, 这样两者不会互相打架。
     */
    private record Claimed(EventOutbox row,
                           Future<?> future,
                           AtomicReference<TaskState> state,
                           long submitNanos) { }
}
