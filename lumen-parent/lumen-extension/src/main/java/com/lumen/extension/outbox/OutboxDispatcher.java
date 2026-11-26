package com.lumen.extension.outbox;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.module.SimpleModule;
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
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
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
 *       ({@code WHERE status='PENDING' AND deleted = 0 AND version = #{version}}),
 *       {@code rowsAffected==1} 才算认领到手。
 *       <b>这就是「同一行只会被一个 dispatcher 处理」的保证</b>;
 *       并且带<b>乐观版本闸</b>（{@code AND version = #{version}}）⇒ 手里握着陈旧快照的
 *       dispatcher 认领不到 ⇒ 不会用陈旧的 {@code retry_count} 覆盖新值。</li>
 *   <li><b>消费 + 记账</b> —— 认领成功的行被推进到 {@code PROCESSING}, 消费在
 *       <b>另一个线程</b>（{@code outboxExecutor}）+ <b>另一个事务</b>里跑, 成功标
 *       {@code DONE}, 失败记一次并退回 {@code PENDING}（带退避）或 {@code DEAD_LETTER}。
 *       记账那条 SQL 也带<b>版本闸</b>（{@code AND version = #{claimVersion} + 1}）⇒
 *       只有<b>本次认领的那一次</b>能记账（详见 {@code EventOutboxMapper}）。</li>
 * </ol>
 *
 * <p><b>为什么要把消费放到另一个线程 + 另一个事务</b>: 4.8 的 dispatcher 在
 * 「一个大事务」里 for 循环消费, 消费方抛异常会把整批的状态更新一起回滚
 * ⇒ 一条坏事件能拖垮整批。4.9 改成: 认领单独提交（消费期间行处于 PROCESSING,
 * 别的 dispatcher 抢不走 —— 只有回收器在判龄超时后才会把它退回 PENDING,
 * 而 {@code OutboxStaleProcessingReaper} 的<b>构造期校验</b>保证
 * {@code processing-timeout-ms > dispatch-timeout-ms}）,
 * 消费在独立事务里跑, 记账也独立提交 ⇒ 三段互不牵连。
 * <p><b>⚠️「独立事务」的准确含义</b>: 是「<b>每条事件一个独立事务</b>（消费一个、
 * 记账一个）」, <b>不是</b>「消费方自己的 {@code @Transactional} 边界独立」——
 * 同步 listener 若自己带 {@code @Transactional}（默认 REQUIRED）会<b>加入</b>
 * dispatcher 的事务, 而不是自己开事务。
 * <p><b>4.9 起</b>：outbox 消费者的 listener <b>不再标 {@code @Async}</b> ——
 * 由 {@code OutboxDispatcher} 在 {@code outboxExecutor} 线程 + 独立事务里
 * <b>同步</b>调用 ⇒ listener 的异常会<b>原样抛回</b> dispatcher
 * ⇒ dispatcher 记一次失败（{@code retry_count+1}、写 {@code last_error}）并按退避表重投。
 * （4.9 之前 listener 自己带 {@code @Async}, 在另一个线程上并行跑,
 * 异常回不到 dispatcher ⇒ outbox 行照样被标 DONE ⇒ <b>失败被永久吞掉</b>。）
 * <p>（另外还有 <b>2 个</b>带 {@code @Async("outboxExecutor")} 的 listener ——
 * {@code ClosingEventListener} / {@code WmsOutboundShippedListener} ——
 * 但它们订阅的是<b>非 outbox</b> 的 {@code ApplicationEvent}
 * （由业务代码直接 {@code publishEvent}）⇒ <b>不在</b> dispatcher 的链路里。）
 *
 * <p><b>状态迁移</b>:
 * <ul>
 *   <li>成功 → {@code DONE}
 *       <br><b>{@code DONE} 的含义 (4.9 起)</b>: 消费方法<b>正常返回</b>
 *       （4.9 之前 listener 带 {@code @Async} ⇒ {@code DONE} 只代表
 *       「投递动作没抛异常」, 不代表消费方把活干完了 ⇒ listener 的失败
 *       根本进不了 outbox 的重试链路。）</li>
 *   <li>失败且未达 maxRetries → {@code PENDING} + 退避
 *       (1→30s, 2→120s, ≥3→600s) 写在 {@code nextRetryAt}</li>
 *   <li>失败且达到 maxRetries → {@code DEAD_LETTER}</li>
 * </ul>
 *
 * <p><b>等待预算</b>: {@code dispatch-timeout-ms}（默认 30s）扮演<b>两个</b>角色:
 * <ul>
 *   <li><b>认领预算</b> —— 从 {@code dispatch()} 起点算起, 超过就不再认领新行
 *       （<b>没轮到认领</b>的行保持 {@code PENDING}, 下一轮再来;
 *        <b>已经认领</b>的行此刻是 {@code PROCESSING} —— 见上面第 2 步）;</li>
 *   <li><b>行级预算</b> —— 每一行<b>各自</b>享有完整的 {@code dispatch-timeout-ms}
 *       消费时间（从它<b>提交</b>那一刻起算）⇒ 迟认领的行不会被饿死。</li>
 * </ul>
 * ⇒ 一批的墙钟上限 ≈ 2 × {@code dispatch-timeout-ms}（认领预算 + 最后一行的行级预算）,
 * <b>不会</b>退化成「50 行 × 30s」。
 * （严格说还要加上「每个过期任务最多阻塞 {@code CANCEL_GRACE_MS}(5s) 的中断宽限」,
 * 最多加 {@code maxInflight} 倍。）
 * <p>dispatcher 等的是「<b>任意一个</b>任务完成」（完成信号队列）, 不是逐行串行等
 * ⇒ 一个慢消费者不会把整个窗口堵住。
 *
 * <p><b>时钟</b>: {@code next_retry_at} 的写侧（{@code DefaultEventBus.publish} 的
 * {@code event.getOccurredAt()} 与本类的退避计算）和读侧（候选查询的 {@code #{now}}）
 * <b>都是 JVM 时钟</b> ⇒ 同源, 不受应用机与 DB 机时钟漂移影响。
 *
 * <p><b>JSON 反序列化</b>: 用 Jackson（不是 Hutool）—— 事件类是不可变的
 * （Lombok {@code @Getter}, 没有 setter, 字段全是 {@code private final}）。
 * Hutool 的 {@code JSONUtil.toBean} 依赖 JavaBean 约定（<b>无参构造器 + setter</b>),
 * 对这些只有 {@code @JsonCreator} 构造器的事件类<b>根本造不出对象</b> ——
 * 实测直接抛 {@code cn.hutool.core.convert.ConvertException}。
 * Jackson 走 {@code @JsonCreator} 的<b>构造器参数绑定</b>还原业务字段;
 * {@code Visibility.ANY} 只负责 {@code DomainEvent.eventId} 这类
 * <b>没有构造器参数</b>的 final 字段（用反射写入）。
 *
 * <p><b>⚠ {@code DomainEvent.occurredAt} 的往返（4.10 起已修）</b>:
 * {@code DomainEvent.occurredAt} <b>参与反序列化</b> ⇒ dispatcher 反序列化出的事件,
 * 它的 {@code occurredAt} 是<b>事件真正发生的时刻</b>, 不是派发时刻
 * （payload 里<b>没有</b> {@code occurredAt} 的行除外 ⇒ 那时落到字段初始化值,
 * 即反序列化那一刻）。
 * <p>它<b>一直</b>带 {@code @JsonIgnore}（outbox 上线那次提交 {@code 98d8546}
 * 就有了 ⇒ <b>早于 4.9</b>）⇒ Jackson 根本不读它 ⇒ dispatcher 反序列化出的事件其
 * {@code occurredAt} = <b>派发时刻</b> ⇒
 * {@code DeliveryExceptionStateChangedEventListener} 用它写
 * {@code t_sla_event.occurred_at} ⇒ {@code EscalationServiceImpl.resolveStart()}
 * 这个 <b>SLA 计时起点</b> 会比真实发生时刻晚「一个 poll 周期(2s) + 队列积压」。
 * <p>⚠ <b>4.9 之前没有这个漂移</b>: 那时 {@code DefaultEventBus.publish} 既直发、
 * 又写 outbox 行 ⇒ listener 被投递两次（一次直发 ⇒ {@code occurredAt} = 真实发生时刻;
 * 一次经本类 ⇒ = 派发时刻）; 而 {@code t_sla_event} 的 UNIQUE KEY
 * {@code (exception_id, event_type, current_level, deleted)} 让<b>先落库的那行留下</b>
 * ⇒ 直发那次（真实发生时刻）赢 ⇒ <b>{@code @JsonIgnore} 一直都在, 是 4.9 删掉直发
 * 才让这个漂移显形</b>。
 * <p>代价与前提: payload 的 {@code occurredAt} 是 <b>Hutool 写的 epoch millis</b>
 * ⇒ Jackson 必须能吃裸时间戳 ⇒ 本类的 {@code MAPPER} 注册了
 * {@link EpochMillisLocalDateTimeDeserializer}（<b>只接管数字 token</b>,
 * 其余仍委托 {@code JavaTimeModule} 的默认实现）⇒ <b>存量行照读, 不会变成毒丸</b>。
 *
 * <p><b>重试次数</b>: 一行最多被尝试 {@code maxRetries} <b>总</b>次
 * （首次 + ({@code maxRetries}-1) 次重试）。第 {@code maxRetries} 次失败后转
 * {@code DEAD_LETTER}。
 */
@Slf4j
@Component
public class OutboxDispatcher {

    /** 中断之后, 等消费方真正退出的宽限时间 (ms)。 */
    private static final long CANCEL_GRACE_MS = 5_000L;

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
            // ⚠️ 本 MAPPER **只用于读**（唯一的调用点是 parseEvent 里的 readValue）⇒
            //    下面那个 WRITE_DATES_AS_TIMESTAMPS=false 只管**写侧** ⇒ 对本类**没有作用**
            //    （payload 的**写侧**是 Hutool 的 JSONUtil.toJsonStr, 与这个 mapper 无关）。
            //
            // ⚠️ 4.10: occurredAt 现在**要**从 payload 读回来了（修 4.9 引入的
            //    「SLA 计时起点漂移」回归）。payload 是 Hutool 写的, occurredAt
            //    在里面一直是 epoch millis ⇒ 必须让 LocalDateTime 能吃裸时间戳,
            //    否则 MismatchedInputException: raw timestamp (...) not allowed for
            //    java.time.LocalDateTime ⇒ **存量 outbox 行会全部变成毒丸**。
            //    ⇒ 注册 EpochMillisLocalDateTimeDeserializer: 它只接管数字 token,
            //    其余 token 仍委托 JavaTimeModule 的默认实现 ⇒ 既有行为不变。
            //
            // ⚠️ **注册顺序是承重的**: 必须在 JavaTimeModule **之后** ——
            //    实测(4.10): 顺序对调 ⇒ 回到 MismatchedInputException
            //    ⇒ 存量行全部变成毒丸。**不要**把这两行的先后调换。
            .registerModule(new JavaTimeModule())
            .registerModule(new SimpleModule("epoch-millis-localdatetime")
                    .addDeserializer(LocalDateTime.class, new EpochMillisLocalDateTimeDeserializer()))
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

    /**
     * 返回核心事件类型映射（类型字符串 → 事件类）。
     *
     * <p>只含 {@code lumen-extension} 自带的 {@code country.*} 类型；
     * 下游模块的类型由各自的 {@link DomainEventTypeRegistrar} bean 注册，
     * 那部分<b>不在</b>本方法里（合并后的全量视图见 {@link #resolveEventTypeMap()}）。
     *
     * <p>给 4.10 的注册表覆盖哨兵用（断言「每个 {@link DomainEvent} 子类都有注册」）。
     * 返回的是那张 {@code Map.of(...)} 本身 ⇒ 不可变, 调用方改不了。
     */
    public static Map<String, Class<? extends DomainEvent>> coreEventTypes() {
        return CORE_EVENT_TYPES;
    }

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
        if (props.getDispatchTimeoutMs() <= 0) {
            throw new IllegalStateException(String.format(
                    "lumen.outbox.dispatch-timeout-ms (%d) 必须 > 0 —— 否则认领预算恒为过期, "
                    + "dispatcher 一行也认领不到, 且没有任何告警",
                    props.getDispatchTimeoutMs()));
        }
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
        try {
            dispatch();
        } catch (RuntimeException | Error e) {
            // ⚠ **只记一条**（4.9 round 6）: 不 catch 的话, dispatch() 内部记一条 ERROR,
            // Spring 的 DelegatingErrorHandlingRunnable (LOG_AND_SUPPRESS_ERROR_HANDLER)
            // 再记一条 ⇒ 同一个异常两条 ERROR。
            // dispatch() 自己已经 log.error 过（含在飞任务数）⇒ 这里**不再重复记 error**,
            // 只补一条 debug 作为上下文。
            // ⚠ 4.9 round 9: **不把 e 当 throwable 传** —— 同一个栈已经由
            //   dispatch() 那条 log.error 打过了（dispatch() 的 catch 是先 log 再 rethrow
            //   ⇒ 从 dispatch() 逸出的每个异常都已经打过 ERROR）⇒ 这里再带一份栈
            //   就是同一个栈打两遍。
            //   ⚠ round 9 之前这里是 log.debug("...", e.getMessage(), e) ⇒ 带着栈 ——
            //   而本仓库**默认** logging.level.com.lumen=DEBUG
            //   （lumen-bootstrap/src/main/resources/application.yml:13,
            //     application-dev.yml 不覆盖, application-test.yml:28 同）
            //   ⇒ DEBUG 本来就开着 ⇒ 同一个栈**默认就打两遍**（一条 ERROR + 一条 DEBUG）。
            //   ⚠ 4.9 round 7 的「log.error → log.warn」降级只解决了「两条 ERROR」,
            //   没解决「ERROR + DEBUG」—— 而那次降级是在 **generic 分支**
            //   （本文件里 catch (RuntimeException | Error) 那条）,
            //   **本行从来就是 log.debug**。
            log.debug("Outbox scheduled dispatch failed: {}", e.getMessage());
        }
    }

    /**
     * 派发一批到期的事件（4.9 三段式）。
     *
     * <p><b>本方法自己不开事务</b>: 三段各自用 {@code REQUIRES_NEW} 的
     * {@link TransactionTemplate}, 互不牵连:
     * <ul>
     *   <li>选候选 —— 独立事务（只是一条 SELECT, 但要有确定的可见性快照）</li>
     *   <li>认领 —— 独立事务（必须立刻提交, 否则消费期间行还是 PENDING, 会被别人抢）</li>
     *   <li>消费 —— 独立事务（<b>每条事件一个</b>, 失败只回滚这一条的消费）</li>
     *   <li>记账 —— 独立事务（标 DONE / 记失败）</li>
     * </ul>
     *
     * <p><b>窗口化提交</b>: 在飞任务数上限 = 线程池的 <b>core</b> 线程数,
     * <b>只有腾出空位才认领下一行</b> ⇒ 没轮到的候选行保持 {@code PENDING}
     * （不会被误记成失败, 也不会被反复 claim/release 打数据库）。
     * 取 core 而不是 max 是因为 {@code ThreadPoolExecutor.execute()} 在
     * 「队列没满」时<b>不涨池</b> ⇒ 生产配置 (core=2 / max=8 / queue=200) 的
     * <b>有效并发度是 2</b>。
     *
     * <p><b>两个预算</b>: 认领预算（从本方法起点算起, 只管「还认不认领新行」）
     * 与行级预算（每一行各自享有的完整超时, 从它提交那一刻起算）——
     * <b>分开算</b> ⇒ 迟认领的行不会被饿死, 而一批的墙钟上限 ≈ 2 × 超时
     * （严格说还要加上「每个过期任务最多阻塞 {@code CANCEL_GRACE_MS}(5s) 的中断宽限」,
     * 最多加 {@code maxInflight} 倍）。
     *
     * <p><b>等「任意一个」完成</b>: 任务体退出时往一个完成信号队列里发信号,
     * 本方法用 {@code completions.poll(wait, NANOSECONDS)} 等任意一个 ——
     * <b>不是</b>逐行 {@code future.get()} ⇒ 一个慢消费者不会把整个窗口堵住。
     */
    public void dispatch() {
        // 在飞任务表 —— 声明在 try 之前, 好让 finally 无论从哪条路退出都能结算它。
        List<DeliveryTask> inflight = new ArrayList<>();
        try {
            dispatch0(inflight);
        } catch (RuntimeException | Error t) {
            log.error("Outbox dispatch aborted with {} in-flight task(s): {}",
                    inflight.size(), t.getMessage(), t);
            throw t;
        } finally {
            // 在飞任务**不能被遗弃** —— 它们已经被认领成 PROCESSING 了。
            // 不在这里结算 ⇒ 那些行既没记 DONE、也没记失败、也没退回 PENDING
            // ⇒ 停在 PROCESSING ⇒ 回收器判龄后重投 ⇒ **重复投递**（哪怕第一次已成功）。
            expireAll(inflight);
        }
    }

    /**
     * 真正干活的方法 —— 被 {@link #dispatch()} 调用。
     *
     * <p><b>为什么拆成两个</b>（4.9 round 6）: 入口的校验必须落在<b>同一个 catch</b> 里
     * ⇒ 同一次失败只记<b>一条</b> ERROR。若这些校验留在 {@code dispatch()} 之外,
     * 异常会绕过 {@code dispatch()} 的 catch ⇒ 既漏记 ERROR、又在调度入口被 Spring 记第二条。
     * <p><b>入口一共有两处校验</b>（4.9 round 8 订正）:
     * <ul>
     *   <li><b>超时下界</b> —— 本方法里<b>显式</b>的 {@code if};</li>
     *   <li><b>executor 未初始化</b> —— <b>隐式</b>: {@code getThreadPoolExecutor()} 自己
     *       抛 {@code IllegalStateException}（Spring 的 {@code Assert.state}）——
     *       源码里<b>没有</b>对应的 {@code if}（round 7 已删掉那个 null 分支,
     *       因为它<b>永远走不到</b>: {@code getThreadPoolExecutor()} 从不返回 null）。</li>
     * </ul>
     * 两处都在 {@code dispatch()} 的 try 里 ⇒ 走同一条 catch ⇒ 只记一条 ERROR。
     *
     * @param inflight 在飞任务表 —— 由 {@link #dispatch()} 创建并持有,
     *                 这里只往里加 ⇒ {@code dispatch()} 的 finally 结算得到。
     */
    private void dispatch0(List<DeliveryTask> inflight) {
        // 运行期再校验一次（4.9 round 6）: 构造期的 fail-fast 只挡住**启动时**配错;
        // props 是可变 bean ⇒ 运行期被改成 0 同样会让「认领预算恒过期」
        // ⇒ 一行也认领不到且无告警。
        if (props.getDispatchTimeoutMs() <= 0) {
            throw new IllegalStateException(String.format(
                    "lumen.outbox.dispatch-timeout-ms (%d) 必须 > 0 —— 否则认领预算恒过期, "
                    + "dispatcher 一行也认领不到, 且没有任何告警",
                    props.getDispatchTimeoutMs()));
        }
        LocalDateTime now = LocalDateTime.now();
        List<EventOutbox> candidates = txNew.execute(status ->
                outboxMapper.selectPendingBatch(props.getBatchSize(), now));
        if (candidates == null || candidates.isEmpty()) {
            return;
        }
        // 每批只构建一次类型表（原来每行构建一次）
        Map<String, Class<? extends DomainEvent>> typeMap = resolveEventTypeMap();

        // ⚠ 这里**不需要** null 判断: Spring 的 ThreadPoolTaskExecutor.getThreadPoolExecutor()
        //   在 executor 未 initialize() 时**直接抛** IllegalStateException
        //   ("ThreadPoolTaskExecutor not initialized") —— 字节码里是 Assert.state(...),
        //   它**从不返回 null** ⇒ 加 null 分支只是死代码。
        ThreadPoolExecutor pool = outboxExecutor.getThreadPoolExecutor();
        // 在飞任务数上限 = 线程池的 **core** 线程数。
        // ThreadPoolExecutor 在「队列没满」时**不会**涨到 max ⇒ 有效并发度 = core。
        int maxInflight = Math.max(1, pool.getCorePoolSize());
        long timeoutNanos = TimeUnit.MILLISECONDS.toNanos(props.getDispatchTimeoutMs());

        // **认领预算** —— 只管「还认不认领新行」, 不管已认领行的等待
        long claimDeadlineNanos = System.nanoTime() + timeoutNanos;

        // 完成信号队列 —— 任何任务结束（成功 / 失败 / 被取消）都往这里放一个信号。
        // 用它而不是逐个 future.get() 是为了**不等最慢的那个**:
        // 逐行串行等 ⇒ 一个慢消费者会把整个窗口堵住 ⇒ 吞吐掉到 1/窗口大小。
        BlockingQueue<DeliveryTask> completions = new LinkedBlockingQueue<>();

        int next = 0;
        while (true) {
            // ---- 补窗口: 只有腾出空位 **且** 认领预算没耗尽 才认领下一行 ----
            //    ⇒ 没轮到的候选行保持 PENDING, 不会被误记失败, 也不会被反复 claim/release。
            while (inflight.size() < maxInflight
                    && next < candidates.size()
                    && System.nanoTime() < claimDeadlineNanos) {
                DeliveryTask t = claimAndSubmit(candidates.get(next++), typeMap, pool,
                        completions, timeoutNanos);
                if (t != null) {
                    inflight.add(t);
                }
            }
            if (inflight.isEmpty()) {
                return;
            }
            // ---- 等**任意一个**完成（或最早到期的时刻到达）----
            long wait = earliestRemainingNanos(inflight);
            if (wait <= 0) {
                expireOverdue(inflight);
                continue;
            }
            DeliveryTask done;
            try {
                done = completions.poll(wait, TimeUnit.NANOSECONDS);
            } catch (InterruptedException ie) {
                // ⚠ **不要**在这里重新置位中断标志（4.9 round 6）:
                // poll() 抛 InterruptedException 时**已经把标志清掉了**;
                // 重新置位 ⇒ 后面的 finally (expireAll → expire → awaitExit)
                // 会把标志**恢复**回去 ⇒ 标志会**留在本轮**的调度线程上
                // ⇒ 本轮剩下的代码带着一个「陈旧的中断标志」跑。
                // ⚠ 4.9 round 10 订正: 这一段原先接着写「⇒ 下一轮 poll() 立刻抛
                //   InterruptedException ⇒ dispatcher 每轮「认领 → 立刻中止 → 退回 PENDING」
                //   ⇒ outbox 静默停摆」—— **那也是假的**: 标志**不跨轮**
                //   （JDK 的 runWorker 在下一轮开头会清掉它 ⇒ 见下面那段）。
                // （补: 为什么删掉置位之后线程是干净的: awaitExit 只在「任务体还没退出」那条支路被调用,
                //   它进入时先 Thread.interrupted() 清一次标志并记住原值, 只在「进入时已置位」才恢复;
                //   而 poll() 抛 InterruptedException 时**已经把标志清掉了** ⇒ 进入 awaitExit 时标志是 clear
                //   ⇒ 不会被恢复; 「一次都没跑」那条支路根本不碰标志 ⇒ 两条路出来标志都是 clear。
                //   ⚠ 唯一的例外（4.9 round 8 订正）: await 期间**又来一次**中断
                //   ⇒ awaitExit 自己的 catch (InterruptedException) 会
                //   Thread.currentThread().interrupt() **重新置位** ⇒ 出来时标志是 set。
                //   ⚠ 4.9 round 10 订正: 上一版**这段**（round 9 的「唯一的例外」段）写
                //   「⇒ 下一轮 poll() 立刻抛 InterruptedException ⇒ 静默停摆仍可能复现」
                //   —— **那是假的**:
                //   JDK 的 ThreadPoolExecutor.runWorker 在**每次** worker 迭代开头
                //   调 Thread.interrupted()（**清标志**）;
                //   Spring 的 @Scheduled 走 ThreadPoolTaskScheduler → ScheduledThreadPoolExecutor
                //   （本仓库**没有**自定义 TaskScheduler ⇒ 用 Spring Boot 默认那个,
                //     而它底层的执行器就是一个 ScheduledThreadPoolExecutor 子类）,
                //   而 ScheduledThreadPoolExecutor **不覆盖** runWorker
                //   ⇒ 上一轮末尾置位的标志, 下一轮进来时**已被清掉**
                //   ⇒ **不会**出现「下一轮 poll() 立刻抛 InterruptedException」。
                //   ⇒ 残留标志在本轮内的影响也有限: 本轮后续唯一**会被中断打断的**
                //   等待点是 awaitExit（结算里的 DB 写也会阻塞, 但**不可被中断打断**）,
                //   而 awaitExit **进门前**先 Thread.interrupted() 清一次
                //   ⇒ 不会误判成「消费方不理会中断」。
                //   ⚠ 唯一**不清**标志的情形: 线程池已在 STOP 状态（调度器正在关停）
                //   ⇒ runWorker 的 || 短路, Thread.interrupted() 根本没被求值
                //   ⇒ 标志保留 —— 但那时调度器本身就要走了。
                //   ⇒ 所以本分支只保证「不**主动**置位」; 「出来时一定是 clear」**不成立**,
                //   但「残留标志会毒害下一轮」**也不成立**。）
                log.warn("Outbox dispatch interrupted; settling {} in-flight task(s)",
                        inflight.size());
                return;   // finally 会把在飞任务统一结算掉
            }
            if (done != null) {
                inflight.remove(done);
                accountCompleted(done);
                continue;
            }
            // poll 超时 ⇒ 最早到期的那个到点了
            expireOverdue(inflight);
        }
    }

    /** 最早到期的那一行还剩多久（ns）。 */
    private long earliestRemainingNanos(List<DeliveryTask> inflight) {
        long earliest = Long.MAX_VALUE;
        for (DeliveryTask t : inflight) {
            earliest = Math.min(earliest, t.rowDeadlineNanos);
        }
        return earliest - System.nanoTime();
    }

    /** 把所有「已过行级预算」的任务按超时处理。 */
    private void expireOverdue(List<DeliveryTask> inflight) {
        long now = System.nanoTime();
        for (Iterator<DeliveryTask> it = inflight.iterator(); it.hasNext(); ) {
            DeliveryTask t = it.next();
            if (t.rowDeadlineNanos <= now) {
                it.remove();
                expire(t);
            }
        }
    }

    /** 全部按超时处理（dispatcher 被中断 / dispatch() 抛异常时）。 */
    private void expireAll(List<DeliveryTask> inflight) {
        for (DeliveryTask t : inflight) {
            try {
                expire(t);
            } catch (RuntimeException | Error e) {
                // 记账本身失败（DB 抖动）⇒ 这一行停在 PROCESSING, 交给回收器判龄重投。
                // 这里**不能**再抛 —— 否则会盖掉 dispatch() 的原始异常。
                log.error("Failed to account an expired outbox task: eventId={} id={}",
                        t.row.getEventId(), t.row.getId(), e);
            }
        }
        inflight.clear();
    }

    /**
     * 认领一行 + 提交消费任务。
     *
     * @return 认领并提交成功返回 {@link DeliveryTask}; 下面这几支**返回 {@code null}**:
     *         <ul>
     *           <li>版本快照为 null（候选查询没读出 version 列）⇒ <b>不碰这一行</b>;</li>
     *           <li>认领失败（被别人抢走 / 版本快照陈旧）⇒ <b>不碰这一行</b>
     *               —— 不记成功也不记失败;</li>
     *           <li>毒丸消息（事件类型没注册 / payload 解析不了）⇒ <b>内部已记一次失败</b>;</li>
     *           <li>executor <b>拒收</b>（{@link RejectedExecutionException}）
     *               ⇒ <b>内部已把行原样退回 PENDING</b>（不算一次失败）
     *               —— ⚠ 这句的前提是<b>结算本身没失败</b>（结算自己抛异常时,
     *               那一行会停在 PROCESSING, 由回收器判龄回收）。</li>
     *         </ul>
     *         ⚠ 还有一支**不返回 null**: executor <b>没能接受</b>任务但抛的不是
     *         {@code RejectedExecutionException}（generic 分支）⇒ 那里是
     *         {@code throw e}, 让异常冒泡打断整批（规格 §3.2 只要求
     *         {@code RejectedExecutionException} 不能冒泡）。
     */
    private DeliveryTask claimAndSubmit(EventOutbox row,
                                        Map<String, Class<? extends DomainEvent>> typeMap,
                                        ThreadPoolExecutor pool,
                                        BlockingQueue<DeliveryTask> completions,
                                        long timeoutNanos) {
        // **认领令牌**: 候选查询那一刻读出来的 version 快照。
        // 认领成功时 DB 侧 version + 1 ⇒ 手里握着旧快照的 dispatcher 认领不到
        // ⇒ 它那份陈旧的 retry_count 快照没有机会写回（见 EventOutboxMapper 的 javadoc）。
        //
        // ⚠ 快照为 null **不猜 0**（4.9 round 6）: version 是 INT NOT NULL 列,
        // 读出 null 说明候选查询没读到这一列 ⇒ 此时无法安全认领
        // （猜 0 ⇒ `AND version = 0` 永不匹配 ⇒ 该行每轮都被静默跳过、永不投递）。
        // ⇒ 记 ERROR 并跳过本轮, 让人看得见。
        Integer snapshotVersion = row.getVersion();
        if (snapshotVersion == null) {
            log.error("Outbox row has no version snapshot (id={} eventId={}) —— "
                    + "候选查询没读出 version 列, 无法安全认领, 本轮跳过 "
                    + "(该行会一直留在 PENDING, 需要排查候选查询的列清单)",
                    row.getId(), row.getEventId());
            return null;
        }
        Integer affected = txNew.execute(status ->
                outboxMapper.claimForProcessing(row.getId(), snapshotVersion));
        if (affected == null || affected != 1) {
            // 已经被别的 dispatcher 抢走了（或手里的版本快照已陈旧）—— 跳过, 不碰这一行。
            // 这是**正常**的竞争结果（多实例部署时每次 poll 都会出现）⇒ 用 debug, 免得刷屏;
            // 但**必须留痕** —— 否则「版本一直对不上」会变成看不见的静默丢单。
            log.debug("Outbox claim skipped: id={} eventId={} snapshotVersion={} affected={} —— "
                    + "已被别的 dispatcher 认领, 或版本快照已陈旧",
                    row.getId(), row.getEventId(), snapshotVersion, affected);
            return null;
        }
        DomainEvent event;
        try {
            event = parseEvent(row, typeMap);
        } catch (Exception ex) {
            // 毒丸消息: 事件类型没注册 / payload 解析不了 ⇒ 不进消费阶段, 直接记失败
            bookkeepFailure(row, snapshotVersion, ex);
            return null;
        }
        DeliveryTask task = new DeliveryTask(row, snapshotVersion);
        task.submitNanos = System.nanoTime();
        // 行级预算 = 从**提交时刻**起算的完整 timeout（**不**与批级 deadline 取 min ——
        // 那会让迟认领的行被饿死 ⇒ 迟认领的行只剩批末那一点点预算）
        task.rowDeadlineNanos = task.submitNanos + timeoutNanos;
        try {
            task.future = pool.submit((Runnable) () -> {
                try {
                    // 只有抢到 QUEUED -> RUNNING 的线程才消费 ——
                    // dispatcher 已在超时路径把状态改成 CANCELLED ⇒ 这里直接返回, 一次都没消费。
                    if (!task.tryStart()) {
                        return;
                    }
                    txNew.executeWithoutResult(s -> publisher.publishEvent(event));
                } catch (RuntimeException | Error t) {
                    task.failure = t;
                    throw t;
                } finally {
                    // 记账用的信号: **先**记录结果（failure / consumed 已在上面赋值）,
                    // **再**放信号 + 计数退出 ⇒ latch 的 happens-before 保证
                    // dispatcher 读到的 failure / consumed 是最终值。
                    task.finished.countDown();
                    completions.offer(task);
                }
            });
        } catch (RejectedExecutionException rex) {
            log.warn("Outbox executor rejected task: eventId={}", row.getEventId(), rex);
            // 任务一次都没跑 ⇒ **不算一次消费失败**, 原样退回 PENDING
            // ⚠ 4.9 round 8: 与下面那条 catch 一样, 结算自己抛异常（DB 抖动）不能顶掉
            //   「executor 拒收」这个真正的根因 ⇒ 自己包一层 try/catch。
            //   结算失败 ⇒ 这一行停在 PROCESSING ⇒ 之后由回收器判龄回收 ⇒ 记一次失败
            //   （**未必是真失败** —— 任务体压根没跑过）。
            //   ⚠ 回收会 retry_count + 1 ⇒ **反复**这样会把「一次都没跑过」的行
            //     推进 DEAD_LETTER（与下面 generic 分支那条「假失败推进死信」是同一个 hazards）。
            //   ⚠ 爆炸半径（**前提: 上面那个结算自己失败**; 结算成功时行退回 PENDING,
            //     不停在 PROCESSING）: 现在整批**继续**跑 ⇒ 每轮最多 batchSize（默认 50）行
            //     会认领成功却停在 PROCESSING ⇒ 等回收器判龄后重投（可恢复）。
            try {
                releaseWithoutAttempt(row, snapshotVersion,
                        "executor rejected the task: " + rex.getMessage());
            } catch (RuntimeException | Error settleFailure) {
                log.error("Outbox row settlement failed after the executor rejected the task: "
                                + "eventId={} id={}",
                        row.getEventId(), row.getId(), settleFailure);
            }
            // ⚠ 4.9 round 9 补记: 这一条 catch 住结算异常后**继续往下走**（批次不中断）,
            //   而下面 generic 那条 catch 住后是 `throw e`（批次会中断）。
            //   **这个不对称是有意的**: 规格 §3.2 明写「RejectedExecutionException
            //   不能冒泡」—— 冒泡会让 dispatch() 整批中断、这一 tick 的进度白丢。
            //   两处都 catch 住 settlement 的 `Error`（不让它顶掉原始异常）;
            //   差别只在**原始异常**要不要继续往上抛。
            return null;
        } catch (RuntimeException | Error e) {
            // ⚠ 4.9 round 6: 认领**已成功**但任务没进队列 ⇒ 这一行停在 PROCESSING
            // ⇒ 必须在异常逸出前先结算（原样退回 PENDING, 不计一次失败）,
            // 否则只能等回收器判龄（120s）⇒ 一个「一次都没跑」的任务被记成一次失败
            // ⇒ executor 反复**没能接受**任务的行可能被 max_retries 次这种假失败推进死信（默认 3 次）。
            //   ⚠ 4.9 round 11 订正: 上一版这里写「被反复**拒收**的行」——
            //   「拒收」在本文件里专指 RejectedExecutionException（见上面 @return）,
            //   而**本分支**恰恰是「executor 没能接受任务但抛的不是它」⇒ 用词冲突。
            //   改成「executor 反复**没能接受**任务的行」⇒ 两个分支都涵盖。
            //   （本文件的「毒丸消息」专指「事件类型没注册 / payload 解析不了」, 见上面。）
            // ⚠ 4.9 round 7: 降为 warn —— 同一个异常的**栈**由 dispatch() 那条 ERROR 打一次
            //   ⇒ 这里只打 message（不把 e 当 throwable 传）, 避免同一个栈打两遍。
            //   ⚠ 4.9 round 9 订正: 上一版这里写「生产默认关 DEBUG ⇒ 只一条」——
            //   **那是假的**: 本仓库默认 logging.level.com.lumen=DEBUG
            //   （lumen-bootstrap/src/main/resources/application.yml:13;
            //     application-dev.yml 不覆盖; application-test.yml:28 同）
            //   ⇒ DEBUG 本来就开着 ⇒ 同一个栈**默认就打两遍**（ERROR + DEBUG）。
            //   ⇒ 已改成: scheduledDispatch 那条 debug **不传 throwable**（见那处）
            //   ⇒ 无论 DEBUG 开关如何, 同一个栈都只由 dispatch() 的 ERROR 打一次。
            log.warn("Outbox executor failed to accept task: eventId={} id={} cause={}",
                    row.getEventId(), row.getId(), e.toString());
            // ⚠ 结算必须自己包一层 try/catch: 结算自己抛异常（DB 抖动）会把**原始异常 e 顶掉**
            //   ⇒ 调用方看到的是 DB 异常, 而不是「executor 拒收」这个真正的根因。
            try {
                releaseWithoutAttempt(row, snapshotVersion,
                        "executor failed to accept the task: " + e);
            } catch (RuntimeException | Error settleFailure) {
                log.error("Outbox row settlement failed after the executor refused the task: "
                                + "eventId={} id={}",
                        row.getEventId(), row.getId(), settleFailure);
            }
            // ⚠ 结算失败的后果（4.9 round 8 补记）: 这一行会**停在 PROCESSING**
            //   ⇒ 之后由回收器判龄回收 ⇒ 它会被记**一次失败**（**未必是真失败** ——
            //   任务体压根没跑过）。
            //   这是「不让结算异常顶掉根因」要付的代价 —— 与 expireAll() 里那条
            //   「记账失败 ⇒ 交给回收器」是同一套兜底。
            throw e;
        }
        return task;
    }

    /**
     * 一个任务到了等待上限 —— 按<b>真实结果</b>记账。
     *
     * <p>三种结局, 互斥:
     * <ul>
     *   <li><b>一次都没跑</b>（任务体还没开始）⇒ 取消它 ⇒ 原样退回 {@code PENDING},
     *       {@code retry_count} <b>不变</b> ⇒ 不算一次尝试;</li>
     *   <li><b>跑了并且成功</b>（哪怕被中断过）⇒ 记 {@code DONE} ⇒ <b>不重投</b>
     *       ⇒ 避免「消费成功了却被记失败 ⇒ 30s 后重投 ⇒ 重复消费」;</li>
     *   <li><b>跑了并且失败</b> ⇒ 照常记一次失败（退避重投）。</li>
     * </ul>
     *
     * <p><b>还有第四种</b>: 消费方<b>不理会中断、还在跑</b>（宽限期内没退出）⇒
     * <b>不动这一行</b> —— 留在 {@code PROCESSING} ⇒ 由 {@code OutboxStaleProcessingReaper}
     * 判龄后重投。理由: 现在就记失败 ⇒ 30s 后重投 ⇒ 会与这个<b>还在跑的</b>消费者
     * <b>并发</b>消费同一行 ⇒ 重复消费。（这一条是 at-least-once 的固有代价,
     * 前提是消费侧幂等 —— 规格 §十.2 已经写明。）
     *
     * <p><b>⚠ 另一个方向的风险（同样要诚实记下来）</b>: 「跑了并且成功」这一支
     * <b>包括</b>「消费方被中断后<b>吞掉异常正常返回</b>」的情形 ——
     * 此时 dispatcher 看不到任何失败 ⇒ 记 {@code DONE} ⇒ <b>不重投</b>
     * ⇒ 若那个消费方其实<b>没把活干完</b>, 这一行就<b>不会被再投一次</b>
     * ⇒ <b>丢事件</b>。
     * <p>为什么仍然选「记 DONE」: 「消费成功了却被记失败 ⇒ 退避后重投 ⇒ 重复消费」
     * 是<b>更常见</b>的路径（消费方在最后一刻才完成, 却正好撞上超时）,
     * 而重复消费由消费侧的幂等（唯一键）兜底, <b>丢事件却无法兜底</b>。
     * <p><b>4.9 起</b>：outbox 消费者的 listener 在失败时<b>抛回</b>异常（不再吞）
     * ⇒ 「吞掉中断后正常返回」这条路径在生产 listener 上基本消失。
     *
     * <p><b>包级可见</b>（不是 private）—— 单元测试要能直接驱动这条记账路径。
     */
    void expire(DeliveryTask t) {
        // 结算闸: 同一个任务只允许被记一次账
        // （任务体退出时也会往完成队列里发信号 ⇒ 可能被收割两次）
        if (!t.settle()) {
            return;
        }
        // ① 任务体还没开始跑 ⇒ 取消它 ⇒ 一次都没消费 ⇒ 原样退回 PENDING, 不计失败
        if (t.tryCancelBeforeStart()) {
            t.future.cancel(false);
            releaseWithoutAttempt(t.row, t.claimVersion,
                    "dispatch budget exhausted before the consumer started");
            return;
        }
        // ② 已经在跑（或恰好刚开始跑）⇒ 中断它, 然后**等它真的退出**
        if (t.finished.getCount() != 0) {
            t.future.cancel(true);
            if (!t.awaitExit(CANCEL_GRACE_MS)) {
                log.error("Outbox consumer did not exit within {}ms after interrupt; "
                                + "leaving the row PROCESSING for the stale-processing reaper: "
                                + "eventId={} id={}",
                        CANCEL_GRACE_MS, t.row.getEventId(), t.row.getId());
                return;
            }
        }
        // ③ 任务体已退出 ⇒ 按**真实结果**记账
        accountOutcome(t);
    }

    /** 任务体已退出 ⇒ 按它自己的结果记账。 */
    private void accountOutcome(DeliveryTask t) {
        if (t.failure != null) {
            bookkeepFailure(t.row, t.claimVersion, t.failure);
        } else if (t.consumed) {
            // 消费方跑完了（哪怕中途被中断过）⇒ 记 DONE, **不重投** ⇒ 避免重复消费
            bookkeepSuccess(t.row, t.claimVersion);
        } else {
            // 一次都没跑（被 dispatcher 在启动前取消了）
            releaseWithoutAttempt(t.row, t.claimVersion, "task was cancelled before it started");
        }
    }

    /** 正常完成（任务体发来了完成信号）⇒ 按真实结果记账。 */
    private void accountCompleted(DeliveryTask t) {
        if (!t.settle()) {
            return;
        }
        accountOutcome(t);
    }

    /**
     * 「一次都没跑」的行退回 PENDING —— <b>不增加 retry_count</b>。
     *
     * <p>{@code markFailed} 的 SQL 是 {@code SET retry_count = #{retryCount}}（显式赋值）,
     * 所以传<b>原值</b>就等于「不改计数」⇒ <b>这条路径</b>不会因为「排不上队」把事件推进死信
     * （⚠ 但整行<b>未必</b>永远不进死信 —— 见下面那段「⚠ 但这不等于…」）。
     *
     * <p><b>⚠ 退避阶梯不会前进</b>: 退避取的是 {@code backoffSeconds(retryCount + 1)},
     * 而 {@code retryCount} 就是行里<b>原来那个</b>计数（本方法不递增它）⇒
     * 阶梯<b>停在原地</b>: 一次都没失败过的行恒是第一档 30s, 已经失败过一次的行
     * 保持第二档 120s ⇒ 池被占满时行会按这个<b>固定</b>间隔反复重试。
     * <p><b>⇒ 这条路径自己不会把行推进死信</b>: 进死信靠的是 {@code retry_count} 累加到
     * {@code max_retries}, 而这条路径<b>不累加</b> ⇒ 被池反复拒收的行
     * <b>不会因为「排不上队」而进 {@code DEAD_LETTER}</b>。这正是「排不上队<b>不算</b>一次消费失败」
     * 的设计（代价: 这种行会一直留在 outbox 表里, 直到池腾出位置把它投出去）。
     * <p><b>⚠ 但这不等于「这一行永远不会进死信」</b>（4.9 round 8 订正）: 若进程恰好崩在
     * 「认领成功」与「退回 PENDING」之间, 那一行停在 {@code PROCESSING}
     * ⇒ 回收器判龄后回收时**会**累加 {@code retry_count}
     * ⇒ <b>反复</b>崩在同一个位置 ⇒ 反复被回收 ⇒ 反复 +1
     * ⇒ 累加到 {@code max_retries} ⇒ 那一行会进 {@code DEAD_LETTER}。
     * <p>⚠ 而且「反复」这个前提不必成立: 若这一行<b>此前已因真实失败</b>攒到
     * {@code retry_count = max_retries - 1}, 则<b>一次</b>崩溃就够 ⇒ 进死信。
     * <p>那道退避闸的作用: 避免变成「每 2s 轮询一次、每次都把一批行认领了又退回去」
     * 的热循环 —— 退避把重试间隔拉到 <b>至少 30s</b>。
     */
    private void releaseWithoutAttempt(EventOutbox row, Integer claimVersion, String reason) {
        int retryCount = row.getRetryCount() == null ? 0 : row.getRetryCount();
        LocalDateTime nextRetryAt = LocalDateTime.now()
                .plusSeconds(backoffSeconds(retryCount + 1));
        log.warn("Outbox row released without attempt: eventId={} id={} —— {}",
                row.getEventId(), row.getId(), reason);
        Integer affected = txNew.execute(s -> outboxMapper.markFailed(
                row.getId(), claimVersion, OutboxStatus.PENDING.name(), retryCount,
                truncate(reason, 1000), nextRetryAt));
        if (affected != null && affected == 0) {
            // 版本闸 / status 闸 没匹配 ⇒ 本次记账作废（行已被回收、软删, 或已被重新认领）
            log.warn("Outbox row already moved away before release: eventId={} id={}",
                    row.getEventId(), row.getId());
        }
    }

    /** 消费成功 → 标 DONE。 */
    private void bookkeepSuccess(EventOutbox row, Integer claimVersion) {
        LocalDateTime processedAt = LocalDateTime.now();
        Integer affected = txNew.execute(s ->
                outboxMapper.markDone(row.getId(), claimVersion, processedAt));
        if (affected != null && affected == 0) {
            // 版本闸 / status 闸 没匹配 ⇒ 本次记账作废（行已被回收或软删）。
            // **不要**当成成功, 也**不要**再记一次失败（会重复记账）。
            log.warn("Outbox row already moved away before markDone: eventId={} id={} —— "
                    + "行已被回收 / 软删 / 已被重新认领, 本次记账作废", row.getEventId(), row.getId());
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
    private void bookkeepFailure(EventOutbox row, Integer claimVersion, Throwable cause) {
        Throwable root = unwrap(cause);
        int retryCount = (row.getRetryCount() == null ? 0 : row.getRetryCount()) + 1;
        int maxRetries = (row.getMaxRetries() == null ? 3 : row.getMaxRetries());
        boolean dead = retryCount >= maxRetries;
        String status = dead ? OutboxStatus.DEAD_LETTER.name() : OutboxStatus.PENDING.name();
        LocalDateTime nextRetryAt = LocalDateTime.now().plusSeconds(backoffSeconds(retryCount));
        // root.toString() 而不是 root.getMessage(): 后者在**没有 message** 的异常上
        // (显式 new IllegalStateException() 那种无参构造) 是 null ⇒ last_error 会变 NULL ⇒
        // 事后完全看不出失败原因。
        // (JDK 15+ **默认开启** helpful NPE —— JEP 358 在 JDK 14 还要显式加
        //  -XX:+ShowCodeDetailsInExceptionMessages; 本仓库 JDK 17 ⇒ JVM 隐式抛出的
        //  NullPointerException 自带 helpful message, getMessage() 不为 null
        //  —— 这里统一用 toString() 是为了**保证带上异常类型**。)
        String lastError = truncate(root.toString(), 1000);
        log.warn("Outbox dispatch failed: eventId={} retryCount={} status={}",
                row.getEventId(), retryCount, status, root);
        Integer affected = txNew.execute(s -> outboxMapper.markFailed(
                row.getId(), claimVersion, status, retryCount, lastError, nextRetryAt));
        if (affected != null && affected == 0) {
            // 同 bookkeepSuccess: 版本闸 / status 闸 没匹配 ⇒ 本次记账作废,
            // **不要**再调第二次 markFailed（会重复记账）。
            log.warn("Outbox row already moved away before markFailed: eventId={} id={} —— "
                    + "行已被回收 / 软删 / 已被重新认领, 本次记账作废", row.getEventId(), row.getId());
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
        if (s.length() <= max) return s;
        // 按**码点**截断（4.9 round 6）⇒ 不劈开代理对: 异常消息里可能有 BMP 外字符
        // (emoji 等), 按 UTF-16 code unit 截会把代理对劈成两个孤立代理
        // ⇒ 孤立代理在 JDBC 客户端编码成 UTF-8 时会被替换成 '?'（MySQL 收到的是合法的 '?',
        //   utf8mb4 列**不报错**, strict 模式也不报错 —— strict 只在「列字符集装不下该字符」时才报)
        //   ⇒ 也就是说, 这个坑过去没炸不是因为「utf8mb4 能装下孤立代理」, 而是因为它被悄悄换掉了。
        int codePoints = s.codePointCount(0, s.length());
        int end = s.offsetByCodePoints(0, Math.min(max, codePoints));
        return s.substring(0, end);
    }

    /**
     * 任务状态 —— 用来区分「一次都没跑」与「跑了但失败」。
     *
     * <p>CAS 转移只有两条: {@code QUEUED -> RUNNING}（任务体做）、
     * {@code QUEUED -> CANCELLED}（dispatcher 的超时路径做）。
     * 两边只有一个能赢 ⇒ 不会出现「既没跑又记了失败」, 也不会「跑了却当成没跑」。
     */
    enum TaskState { QUEUED, RUNNING, CANCELLED }

    /**
     * 一个已认领的消费任务的运行时状态。
     *
     * <p><b>为什么不用 record</b>: 这里面有可变状态（状态机 / 失败原因 / 结算标志）。
     *
     * <p><b>为什么要有 {@code finished} 这个 latch</b>: {@code Future} 被
     * {@code cancel(true)} 之后**立刻**就是 done, 但**任务体可能还在跑**
     * ⇒ {@code future.isDone()} 回答不了「消费方到底跑完没有」。
     * {@code finished} 由任务体的 {@code finally} 计数 ⇒ 它回答的正是
     * 「消费方有没有真的退出」。
     */
    static final class DeliveryTask {

        final EventOutbox row;

        /**
         * **本次认领用的 version 快照**（不是认领之后的值）——
         * 记账时原样传给 mapper 的 {@code claimVersion} ⇒
         * SQL 里的 {@code version = #{claimVersion} + 1} 正好等于「认领之后的 DB 侧 version」。
         */
        final Integer claimVersion;

        /** QUEUED → RUNNING（任务体做） / QUEUED → CANCELLED（dispatcher 的超时路径做）。 */
        final AtomicReference<TaskState> state = new AtomicReference<>(TaskState.QUEUED);

        /** 任务体**真正退出**的信号。 */
        final CountDownLatch finished = new CountDownLatch(1);

        /** 「这个任务只允许被记账一次」的闸 —— 防止同一个任务被记两次账。 */
        final AtomicBoolean settled = new AtomicBoolean(false);

        /** 消费失败的原因（null = 没失败）。 */
        volatile Throwable failure;

        /** 任务体是否真的开始消费了。 */
        volatile boolean consumed;

        /** 用来中断任务。 */
        Future<?> future;

        /** 提交时刻（{@code System.nanoTime()}）。 */
        long submitNanos;

        /** 这一行的等待上限 = {@code submitNanos + dispatchTimeoutMs}。 */
        long rowDeadlineNanos;

        DeliveryTask(EventOutbox row, Integer claimVersion) {
            this.row = row;
            this.claimVersion = claimVersion;
        }

        /** 任务体第一句 —— 抢到 {@code QUEUED→RUNNING} 的那个线程才消费。 */
        boolean tryStart() {
            if (!state.compareAndSet(TaskState.QUEUED, TaskState.RUNNING)) {
                return false;
            }
            consumed = true;
            return true;
        }

        /** dispatcher 的超时路径 —— 抢到 {@code QUEUED→CANCELLED} ⇒ 这个任务一次都没跑。 */
        boolean tryCancelBeforeStart() {
            return state.compareAndSet(TaskState.QUEUED, TaskState.CANCELLED);
        }

        /** 「只结算一次」的闸。 */
        boolean settle() {
            return settled.compareAndSet(false, true);
        }

        /** 等任务体真正退出（返回 false = 宽限期内没退出）。 */
        boolean awaitExit(long millis) {
            // ⚠ 若当前线程已带中断标志（例如 dispatcher 被中断后走到这里）,
            // finished.await 会**立刻**抛 InterruptedException ⇒ 返回 false
            // ⇒ 被误判成「消费方不理会中断」⇒ 行留在 PROCESSING ⇒ 之后被重投。
            // ⇒ 先清一次标志（记住原值）, 等完再恢复。
            boolean wasInterrupted = Thread.interrupted();
            try {
                return finished.await(millis, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            } finally {
                if (wasInterrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }
}
