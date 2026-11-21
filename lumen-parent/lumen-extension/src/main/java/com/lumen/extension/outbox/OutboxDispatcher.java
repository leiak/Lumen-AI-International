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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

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
     */
    public void dispatch() {
        LocalDateTime now = LocalDateTime.now();
        List<EventOutbox> candidates = txNew.execute(status ->
                outboxMapper.selectPendingBatch(props.getBatchSize(), now));
        if (candidates == null || candidates.isEmpty()) {
            return;
        }

        // ---- 阶段 2: 逐行认领 + 提交消费任务 ----
        List<Claimed> claimed = new ArrayList<>(candidates.size());
        for (EventOutbox row : candidates) {
            Integer affected = txNew.execute(status -> outboxMapper.claimForProcessing(row.getId()));
            if (affected == null || affected != 1) {
                // 已经被别的 dispatcher 抢走了 —— 跳过, 不碰这一行
                continue;
            }
            DomainEvent event;
            try {
                event = parseEvent(row);
            } catch (Exception ex) {
                // 毒丸消息: 事件类型没注册 / payload 解析不了 ⇒ 不进消费阶段, 直接记失败
                bookkeepFailure(row, ex);
                continue;
            }
            try {
                Future<?> future = outboxExecutor.getThreadPoolExecutor()
                        .submit((Runnable) () -> txNew.executeWithoutResult(s -> publisher.publishEvent(event)));
                claimed.add(new Claimed(row, future, System.nanoTime()));
            } catch (RejectedExecutionException rex) {
                log.warn("Outbox executor rejected task: eventId={}", row.getEventId(), rex);
                bookkeepFailure(row, rex);
            }
        }
        if (claimed.isEmpty()) {
            return;
        }

        // ---- 阶段 3: 等消费结果 + 记账 ----
        for (Claimed c : claimed) {
            // 每一行的等待上限从「它自己被提交的那一刻」起算 —— 所有行几乎同时提交,
            // 所以总墙钟时间 ≈ dispatchTimeoutMs, 不会因为串行等待而累加成 N 倍。
            long remaining = c.submitNanos()
                    + TimeUnit.MILLISECONDS.toNanos(props.getDispatchTimeoutMs())
                    - System.nanoTime();
            if (remaining <= 0) {
                c.future().cancel(true);
                bookkeepFailure(c.row(),
                        new TimeoutException("Outbox dispatch timeout after "
                                + props.getDispatchTimeoutMs() + "ms (budget exhausted before wait)"));
                continue;
            }
            try {
                c.future().get(remaining, TimeUnit.NANOSECONDS);
                bookkeepSuccess(c.row());
            } catch (TimeoutException te) {
                c.future().cancel(true);
                bookkeepFailure(c.row(), te);
            } catch (ExecutionException ee) {
                bookkeepFailure(c.row(), ee.getCause() == null ? ee : ee.getCause());
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                c.future().cancel(true);
                bookkeepFailure(c.row(), ie);
            }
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

    private DomainEvent parseEvent(EventOutbox row) throws Exception {
        String type = row.getEventType();
        Class<? extends DomainEvent> targetClass = resolveEventTypeMap().get(type);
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
     * 一行已认领的任务: 行本身 + 消费任务的 Future + 提交时刻。
     *
     * @param submitNanos 提交时刻（{@code System.nanoTime()}）—— 等待超时从它起算,
     *                    这样「每行的等待上限」和「整批的墙钟上限」不会互相打架。
     */
    private record Claimed(EventOutbox row, Future<?> future, long submitNanos) { }
}
