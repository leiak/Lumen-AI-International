package com.lumen.integration;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.lumen.common.tenant.TenantContext;
import com.lumen.cs.dto.SlaConfigDtos;
import com.lumen.cs.entity.SlaEvent;
import com.lumen.cs.mapper.SlaEventMapper;
import com.lumen.cs.service.BusinessCalendarService;
import com.lumen.cs.service.EscalationService;
import com.lumen.cs.service.HolidayService;
import com.lumen.cs.service.SlaConfigService;
import com.lumen.cs.service.SlaEventService;
import com.lumen.dispatch.entity.WmsDeliveryException;
import com.lumen.dispatch.mapper.WmsDeliveryExceptionMapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.outbox.EventOutbox;
import com.lumen.extension.outbox.EventOutboxMapper;
import com.lumen.extension.outbox.OutboxProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * SLA 升级扫描器集成测试 (Iteration 4.2 PR4).
 *
 * <p>覆盖 5 个场景:
 * <ul>
 *   <li>HIGH severity 不超期 → 不写 sla_event, 不发 outbox</li>
 *   <li>HIGH severity 超期 → L1 → L2 升级, 写 ESCALATED + outbox</li>
 *   <li>MEDIUM severity 路由到 MEDIUM config</li>
 *   <li>L1 → L2 → L3 多级升级链 (先后 4 次 scan)</li>
 *   <li>幂等: UNIQUE KEY 阻止重复 ESCALATED 写入</li>
 * </ul>
 *
 * <p>每个测试独占一个 tenantId (从 100000 起, 避开真实业务租户 1), 通过
 * {@code lumen.cs.scan-tenants} 让 {@code com.lumen.cs.service.impl.EscalationServiceImpl}
 * 只扫这个 tenant — 这样测试间不会互相干扰 (即使其他 IT 留 OPEN 工单在 tenant 1).
 *
 * <p><b>4.9 起：投递路径唯一</b>（本 IT <b>故意打开</b>后台 poller ——
 * 它要验的就是后台链路；4.7 收尾时核实过的「IT 依赖 dispatcher 异步链路」
 * 这个事实仍然成立）：
 * <ul>
 *   <li>{@code DefaultEventBus.publish} <b>只写</b> {@code t_event_outbox} 一行 PENDING，
 *       <b>不再直发</b> —— 4.9 删掉了 publish 末尾那次 {@code publishEvent}
 *       （4.7 登记的「同一个事件被消费两次」缺陷到此修掉）;</li>
 *   <li>唯一投递源是 {@code OutboxDispatcher}：选候选 → <b>条件 UPDATE 认领</b>
 *       （{@code UPDATE ... WHERE status='PENDING'}，靠 {@code rowsAffected} 判归属
 *       —— 不再用 4.8 那把行锁）→ 消费 + 记账;</li>
 *   <li>{@code ExceptionEscalatedEventListener} 在 dispatcher 的
 *       {@code outboxExecutor} 线程 + 独立事务里被<b>同步</b>调用
 *       （4.9 去掉了它自己的 {@code @Async}）⇒ 每次消费都会把
 *       {@code wms_delivery_exception.handler} 改回
 *       {@code SlaLevelResolver#pickUserForLevel} 选出的值 —— 该租户有真人时是
 *       <b>真人用户名</b>，没有真人时才兜底 {@code system_{tenantId}_{level}}.</li>
 * </ul>
 * 所以本 IT 里"把 handler 改成 cs_supervisor/cs_manager 来模拟升级"这一步
 * 必须与那条后台写赛跑 — 见 {@link #updateExceptionHandler(long, String)}.
 *
 * <p><b>为什么只有本 IT 开着后台 poller</b>（4.9 门禁 2 修复）: 全仓所有 IT 上下文
 * 默认都关掉了后台 poller（{@link IntegrationBase} 统一设
 * {@code lumen.outbox.enabled=false}）⇒ 其它 IT 运行期间没有后台投递源；
 * 而本 IT 与 {@code OrderBillingAccrualIT} 两个上下文开着后台 poller，
 * 它们在各自类结束后就被 {@code @DirtiesContext(AFTER_CLASS)} 关掉
 * ⇒ 与其它 IT 不重叠（failsafe 串行跑 IT 类）。
 * 若本类没有 {@code @DirtiesContext(AFTER_CLASS)}，它的 poller 会活到 JVM 结束，
 * 继续抢后面 IT 的行 ⇒ 等于没修。
 */
@DisplayName("SLA 升级集成测试")
@TestPropertySource(properties = {"lumen.cs.scan-tenants=100999", "lumen.outbox.enabled=true"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CsEscalationIT extends IntegrationBase {

    @Autowired private SlaEventService slaEventService;
    @Autowired private SlaConfigService slaConfigService;
    @Autowired private BusinessCalendarService businessCalendarService;
    @Autowired private HolidayService holidayService;
    @Autowired private SlaEventMapper slaEventMapper;
    @Autowired private EscalationService escalationService;
    @Autowired private EventBus eventBus;
    @Autowired private EventOutboxMapper outboxMapper;
    @Autowired private WmsDeliveryExceptionMapper dispatchExceptionMapper;
    @Autowired private OutboxProperties outboxProperties;

    /** 测试独占 tenantId. */
    private static final long TEST_TENANT = 100_999L;
    private static final String SCAN_TENANT_KEY = "100999";

    /**
     * handler 观察窗口 (ms): handler 必须在整个窗口内始终等于目标值, 才算「稳住了」.
     *
     * <p>取 3000ms 是为了盖住 {@code OutboxDispatcher} 的一个轮询周期
     * ({@code lumen.outbox.poll-interval-ms}, 默认 2000ms) + listener 在
     * {@code outboxExecutor} 线程上的调度延迟.
     */
    private static final long HANDLER_STABILITY_WINDOW_MS = 3_000L;

    /** 观察窗口内的回读间隔 (ms). */
    private static final long HANDLER_POLL_INTERVAL_MS = 100L;

    /** 「写进去并等它稳住」的总超时 (ms). 超时 ⇒ fail (不静默通过, 也不无限等). */
    private static final long HANDLER_STABLE_TIMEOUT_MS = 20_000L;

    /** 等 outbox 行被 dispatcher 派发完 (status ∉ {PENDING, PROCESSING}) 的上限 (ms). */
    private static final long OUTBOX_DISPATCH_WAIT_MS = 4_000L;

    /**
     * 测试场景期间插入的所有 exception id — tearDown 用来清掉.
     */
    private final java.util.Set<Long> createdExceptionIds = new java.util.HashSet<>();

    /**
     * 为 tenant 创建 SLA configs + business calendar (Mon-Fri 9-18, 无 holiday).
     * config 的 resolveMinutes 故意调小 (30 min) — 测试时 30 分钟前就超期.
     */
    @BeforeEach
    void setUp() {
        TenantContext.set(TEST_TENANT);

        // 清掉之前测试可能留下的事件 (幂等)
        cleanSlaEventsForTenant(TEST_TENANT);

        // Mon-Fri 9-18 (idempotent: catch duplicate if any)
        for (int weekday = 1; weekday <= 5; weekday++) {
            try {
                businessCalendarService.create(TEST_TENANT,
                    new com.lumen.cs.dto.CalendarDtos.CreateRequest(
                        weekday, java.time.LocalTime.of(9, 0), java.time.LocalTime.of(18, 0)));
            } catch (Exception ignored) {
                // already exists
            }
        }
    }

    @AfterEach
    void tearDown() {
        try {
            // 清测试 exception
            for (Long id : createdExceptionIds) {
                try { dispatchExceptionMapper.deleteById(id); } catch (Exception ignored) {}
            }
            // 清测试 SLA events
            cleanSlaEventsForTenant(TEST_TENANT);
        } finally {
            TenantContext.clear();
        }
    }

    /**
     * 自证断言: 本 IT <b>显式打开</b>了后台 poller。
     *
     * <p>基类 {@link IntegrationBase} 统一设 {@code lumen.outbox.enabled=false}
     * ⇒ 本类必须能把它覆盖回 true，否则本 IT 等的后台链路根本不会发生。
     */
    @Test
    @DisplayName("自证: 本 IT 的上下文里后台 poller 是开着的")
    void backgroundPoller_isOn_inThisContext() {
        assertThat(outboxProperties.isEnabled())
                .as("本 IT 显式设了 lumen.outbox.enabled=true ⇒ 后台 poller 必须开着"
                        + "（否则下面的 awaitOutboxDispatched 永远等不到派发）")
                .isTrue();
    }

    @Test
    @DisplayName("HIGH severity: 不超期 → 不写 sla_event, 不发 outbox")
    void highSeverity_underResolve_noEscalation() {
        seedSlaConfigs();

        // 创建 DAMAGE exception, createdAt = 10 分钟前 (resolveMinutes=30, 没超期)
        long exId = insertException("DAMAGE", "OPEN", null,
            LocalDateTime.now().minusMinutes(10));
        createdExceptionIds.add(exId);

        escalationService.scan();

        // 1) 没有 sla_event 写入
        List<SlaEvent> events = slaEventMapper.selectList(new LambdaQueryWrapper<SlaEvent>()
            .eq(SlaEvent::getTenantId, TEST_TENANT)
            .eq(SlaEvent::getExceptionId, exId));
        assertThat(events).isEmpty();

        // 2) 没有 outbox 事件 (exception.escalated)
        List<EventOutbox> outboxes = outboxMapper.selectList(new LambdaQueryWrapper<EventOutbox>()
            .eq(EventOutbox::getEventType, "exception.escalated")
            .eq(EventOutbox::getAggregateId, String.valueOf(exId)));
        assertThat(outboxes).isEmpty();
    }

    @Test
    @DisplayName("HIGH severity: 超期 → L1→L2 升级, 写 ESCALATED + 发 outbox")
    void highSeverity_overResolve_escalatesL1toL2() {
        seedSlaConfigs();

        // DAMAGE exception, createdAt = 7 天前 (resolveMinutes=30, 已超期)
        long exId = insertException("DAMAGE", "OPEN", null,
            LocalDateTime.now().minusDays(7));
        createdExceptionIds.add(exId);

        escalationService.scan();

        // 1) t_sla_event 写入了 1 条 ESCALATED, currentLevel=L1, severity=HIGH
        List<SlaEvent> events = slaEventMapper.selectList(new LambdaQueryWrapper<SlaEvent>()
            .eq(SlaEvent::getTenantId, TEST_TENANT)
            .eq(SlaEvent::getExceptionId, exId));
        assertThat(events).hasSize(1);
        SlaEvent ev = events.get(0);
        assertThat(ev.getEventType()).isEqualTo("ESCALATED");
        assertThat(ev.getCurrentLevel()).isEqualTo("L1");
        assertThat(ev.getSeverity()).isEqualTo("HIGH");
        assertThat(ev.getPayload()).contains("\"fromLevel\"", "L1");
        assertThat(ev.getPayload()).contains("\"toLevel\"", "L2");

        // 2) outbox 写入 1 条 exception.escalated 事件
        List<EventOutbox> outboxes = outboxMapper.selectList(new LambdaQueryWrapper<EventOutbox>()
            .eq(EventOutbox::getEventType, "exception.escalated")
            .eq(EventOutbox::getAggregateId, String.valueOf(exId)));
        assertThat(outboxes).hasSize(1);
        EventOutbox row = outboxes.get(0);
        assertThat(row.getEventType()).isEqualTo("exception.escalated");
        assertThat(row.getAggregateType()).isEqualTo("WmsDeliveryException");
        assertThat(row.getPayload()).contains("\"fromLevel\"", "L1");
        assertThat(row.getPayload()).contains("\"toLevel\"", "L2");
        assertThat(row.getPayload()).contains("\"newHandlerUsername\"", "system_100999_L2");
    }

    /**
     * MEDIUM severity routing — REJECTED exception routes through MEDIUM config.
     *
     * <p>Note: original spec wanted {@code exceptionMediumSeverity_underResponseDue_onlyWritesL1ResponseDue}
     * (testing L1_RESPONSE_DUE event writing when elapsed &gt; responseMinutes but &lt;= resolveMinutes).
     * That behavior lives in {@code com.lumen.cs.listener.DeliveryExceptionStateChangedEventListener}
     * (4.2 PR6 finalize 已落地), 它订阅 {@code DeliveryExceptionStateChangedEvent} 并在
     * 工单状态变成 OPEN 时写 L1_RESPONSE_DUE. 本 IT <b>不覆盖</b>那条路径, 因为
     * {@link #insertException} 直接用 mapper 插行 (绕开 {@code DeliveryExceptionService}),
     * 全程不会发出 {@code DeliveryExceptionStateChangedEvent}.
     */
    @Test
    @DisplayName("MEDIUM severity: REJECTED → MEDIUM 路由正确")
    void mediumSeverity_routesThroughMediumConfig() {
        seedSlaConfigs();

        long exId = insertException("REJECTED", "OPEN", null,
            LocalDateTime.now().minusDays(7));
        createdExceptionIds.add(exId);

        escalationService.scan();

        List<SlaEvent> events = slaEventMapper.selectList(new LambdaQueryWrapper<SlaEvent>()
            .eq(SlaEvent::getTenantId, TEST_TENANT)
            .eq(SlaEvent::getExceptionId, exId));
        assertThat(events).hasSize(1);
        SlaEvent ev = events.get(0);
        assertThat(ev.getEventType()).isEqualTo("ESCALATED");
        assertThat(ev.getCurrentLevel()).isEqualTo("L1");
        assertThat(ev.getSeverity()).isEqualTo("MEDIUM");
        assertThat(ev.getPayload()).contains("\"toLevel\"", "L2");
    }

    @Test
    @DisplayName("L1→L2→L3: handler 含 cs_supervisor 后第二次扫描升级到 L3")
    void escalationChain_l1ToL2ToL3() {
        seedSlaConfigs();

        // 先建一个 L1 状态的异常 (handler=null → L1)
        long exId = insertException("DAMAGE", "INVESTIGATING", null,
            LocalDateTime.now().minusDays(7));
        createdExceptionIds.add(exId);

        // 第一次扫: L1 → L2 (handler 仍然 null ⇒ 层级判定落到 L1 ⇒ 还会再升级到 L2)
        escalationService.scan();

        List<SlaEvent> events = slaEventMapper.selectList(new LambdaQueryWrapper<SlaEvent>()
            .eq(SlaEvent::getTenantId, TEST_TENANT)
            .eq(SlaEvent::getExceptionId, exId));
        assertThat(events).hasSize(1);
        assertThat(events.get(0).getCurrentLevel()).isEqualTo("L1");
        assertThat(events.get(0).getPayload()).contains("\"toLevel\"", "L2");

        // 第二次扫: 仍 handler=null → 仍 L1 → 仍会升 L2. UNIQUE KEY 阻止重复.
        escalationService.scan();
        events = slaEventMapper.selectList(new LambdaQueryWrapper<SlaEvent>()
            .eq(SlaEvent::getTenantId, TEST_TENANT)
            .eq(SlaEvent::getExceptionId, exId));
        // UNIQUE KEY (exception_id, event_type, current_level, deleted) — 第二次不会写入新行
        assertThat(events).hasSize(1);

        // 模拟 dispatch 侧把 handler 升级成 "cs_supervisor_X" → 层级判定 = L2 (走 SlaLevelResolver#resolveLevel).
        // 注意: 这里必须用 updateExceptionHandler (写完并等它稳得住), 不能用一次性
        // updateById —— ExceptionEscalatedEventListener 跑在 dispatcher 的
        // outboxExecutor 线程上, 会并发改同一行
        // (详见 updateExceptionHandler 的 javadoc).
        updateExceptionHandler(exId, "cs_supervisor_42");

        // 第三次扫: handler 含 cs_supervisor → L2 → 升级到 L3
        escalationService.scan();
        events = slaEventMapper.selectList(new LambdaQueryWrapper<SlaEvent>()
            .eq(SlaEvent::getTenantId, TEST_TENANT)
            .eq(SlaEvent::getExceptionId, exId)
            .orderByAsc(SlaEvent::getCurrentLevel));
        assertThat(events).hasSize(2);
        assertThat(events.get(0).getCurrentLevel()).isEqualTo("L1");
        assertThat(events.get(1).getCurrentLevel()).isEqualTo("L2");
        assertThat(events.get(1).getPayload()).contains("\"toLevel\"", "L3");

        // 第四次扫: handler = cs_manager_1 → 层级判定 = L3 (走 SlaLevelResolver#resolveLevel) → config HIGH/L3 的
        // escalate_to_level = null → 不再升级 (下面 hasSize(2) 是在"确实是 L3 不升级"
        // 这个前提下成立的, 而不是碰巧被 UNIQUE KEY 挡下来).
        updateExceptionHandler(exId, "cs_manager_1");
        escalationService.scan();
        events = slaEventMapper.selectList(new LambdaQueryWrapper<SlaEvent>()
            .eq(SlaEvent::getTenantId, TEST_TENANT)
            .eq(SlaEvent::getExceptionId, exId)
            .orderByAsc(SlaEvent::getCurrentLevel));
        assertThat(events).hasSize(2);
    }

    @Test
    @DisplayName("幂等: UNIQUE KEY 阻止并发重复 ESCALATED 写入 + 阻止重复 outbox")
    void idempotency_concurrentScan_writesOnlyOneRow() {
        seedSlaConfigs();

        long exId = insertException("DAMAGE", "OPEN", null,
            LocalDateTime.now().minusDays(7));
        createdExceptionIds.add(exId);

        // 连扫 3 次, 只有 1 条 ESCALATED 行 + 只有 1 条 outbox 事件
        escalationService.scan();
        escalationService.scan();
        escalationService.scan();

        List<SlaEvent> events = slaEventMapper.selectList(new LambdaQueryWrapper<SlaEvent>()
            .eq(SlaEvent::getTenantId, TEST_TENANT)
            .eq(SlaEvent::getExceptionId, exId)
            .eq(SlaEvent::getEventType, "ESCALATED"));
        assertThat(events).hasSize(1);

        // 重要: outbox 也只应该有 1 行 —— 因为 OutboxDispatcher 不按 eventId 去重,
        // 多写一行就会多派发一次。
        //
        // 4.9 起这行断言**可以**读成「listener 只会被调用一次」——
        // DefaultEventBus.publish 不再直发, 事件的**唯一**投递路径是 OutboxDispatcher,
        // 而认领是排他的 (条件 UPDATE 的 rowsAffected 判据) ⇒ 正常路径下同一行只会被消费一次
        // (投递语义是 at-least-once: 进程崩在「认领成功」与「记账完成」之间时, 回收器
        //  会把行退回 PENDING 重投 ⇒ 理论上仍可能二次消费)。
        // (4.9 之前 EventBus 直发 + Dispatcher 再发 ⇒ 同一行被消费两次,
        //  那是 4.7 登记的产品级缺陷, 4.9 已修。)
        List<EventOutbox> outboxes = outboxMapper.selectList(new LambdaQueryWrapper<EventOutbox>()
            .eq(EventOutbox::getEventType, "exception.escalated")
            .eq(EventOutbox::getAggregateId, String.valueOf(exId)));
        assertThat(outboxes).hasSize(1);
    }

    // ================================================================
    // helpers
    // ================================================================

    /**
     * 写入 4 条 SLA config (HIGH/MEDIUM/LOW × L1/L2/L3 等) + resolveMinutes
     * 调小到 30 min 方便测试超期.
     */
    private void seedSlaConfigs() {
        // HIGH L1 → L2 (resolve=30 min)
        tryCreateConfig("HIGH",   "L1", 5,  30,   "L2");
        tryCreateConfig("HIGH",   "L2", 5,  60,   "L3");
        tryCreateConfig("HIGH",   "L3", 5,  120,  null);
        tryCreateConfig("MEDIUM", "L1", 30, 120,  "L2");
        tryCreateConfig("MEDIUM", "L2", 30, 240,  "L3");
        tryCreateConfig("MEDIUM", "L3", 30, 480,  null);
        tryCreateConfig("LOW",    "L1", 60, 360,  "L2");
        tryCreateConfig("LOW",    "L2", 60, 720,  "L3");
        tryCreateConfig("LOW",    "L3", 60, 1440, null);
    }

    private void tryCreateConfig(String severity, String level, int responseMin, int resolveMin, String escalateTo) {
        try {
            slaConfigService.create(TEST_TENANT, new SlaConfigDtos.CreateRequest(
                severity, level, responseMin, resolveMin, escalateTo));
        } catch (Exception e) {
            // already exists (重复测试运行) — 跳过
        }
    }

    /**
     * 直接 INSERT 一行 wms_delivery_exception, with 自定义 createdAt.
     * 绕过 DeliveryExceptionService 因为后者不允许设 createdAt.
     */
    private long insertException(String type, String status, String handler, LocalDateTime createdAt) {
        WmsDeliveryException ex = new WmsDeliveryException();
        ex.setTenantId(TEST_TENANT);
        ex.setOrderId(99L);  // fake; exceptions 不强 FK to wms_delivery_order
        ex.setType(type);
        ex.setStatus(status);
        ex.setDescription("IT test exception");
        ex.setHandler(handler);
        ex.setCreatedAt(createdAt);  // 必须在 MetaObjectHandler strict-fill 之前设
        // MyBatis-Plus ASSIGN_ID 会自动生成 id (null 时), 或用我设的 id
        dispatchExceptionMapper.insert(ex);
        return ex.getId();
    }

    /**
     * 把工单的 handler 改成目标值, 并且<b>确认它稳得住</b>才算成功.
     *
     * <p><b>为什么不能直接 {@code updateById}</b> (4.7 收尾修复时核实的事实):
     * <ul>
     *   <li>{@code ExceptionEscalatedEventListener} 在<b>同一个 JVM</b> 里真实地跑着
     *       （4.9 起它不再自己带 {@code @Async}，而是由 dispatcher 在
     *       {@code outboxExecutor} 线程 + 独立事务里<b>同步</b>调用）—— 它把 handler 改回
     *       {@code SlaLevelResolver#pickUserForLevel} 选出的值 —— 该租户有真人时是
     *       <b>真人用户名</b>，没有真人时才兜底 {@code system_{tenantId}_{level}};</li>
     *   <li>它用的是 {@code updateById} (乐观锁 {@code WHERE id=? AND version=?}).
     *       测试若也用 {@code updateById} 改同一行, 两边撞车时 MyBatis-Plus 对
     *       「0 行更新」<b>不报错</b> ⇒ 测试那次写被静默丢弃, handler 仍是
     *       {@code system_100999_L2} ⇒ 4.11 起层级判定把它读成 <b>L2</b>
     *       （与目标值 {@code cs_supervisor_42} 同层）⇒ 第三次 scan 的结果<b>不受</b>这条竞态影响
     *       ⇒ <b>4.11 之前</b>这里会间歇性失败（那时它被读成 L1 ⇒ 升不到 L3 ⇒
     *       {@code hasSize(2)} 不成立; 整包 bootstrap IT 里复现过, 单独跑本类不容易
     *       撞上 —— 竞态窗口只有几毫秒, 而 OutboxDispatcher 的轮询周期是 2s）。
     *       （这一段的用例重构属于 4.11 Task 8 的范围, 本轮只订正注释）</li>
     *   <li>4.7 登记的另一个既有缺陷 —— {@code DefaultEventBus.publish} 直发 +
     *       {@code OutboxDispatcher} 再发 ⇒ 同一个事件被消费两次 ⇒ listener 写两遍
     *       handler —— <b>4.9 已修</b>（publish 不再直发 ⇒ 投递路径唯一，
     *       认领是排他的 ⇒ 正常路径下同一行只会被消费一次; 投递语义是 at-least-once
     *       —— 进程崩在「认领成功」与「记账完成」之间时回收器会退回重投, 仍可能二次消费）.</li>
     * </ul>
     *
     * <p>本方法的语义 = 「写进去 + 等它稳得住 + 回读断言」:
     * <ol>
     *   <li>先等这条异常对应的 {@code exception.escalated} outbox 行被 dispatcher
     *       派发完 (status ∉ {PENDING, PROCESSING} —— PROCESSING = 已认领、正在消费)
     *       — 派发完之后 dispatcher 不会再重发同一行,
     *       也就不会有「更晚才落地的第二次写」;</li>
     *   <li>用<b>不带乐观锁</b>的条件更新写 handler (entity=null ⇒
     *       {@code OptimisticLockerInnerInterceptor} 直接 return, 不会拼 version 条件)
     *       ⇒ 这次写一定会生效, 不会被并发写 version 静默掉;</li>
     *   <li>在观察窗口内连续回读 — 只要 handler 不是目标值, 说明被异步写覆盖了 ⇒
     *       重写一轮;</li>
     *   <li>最后回读断言 — 不是目标值就 fail (fail-fast), 不让它变成后面某个
     *       {@code hasSize} 断言的费解失败.</li>
     * </ol>
     *
     * <p>总超时 {@value #HANDLER_STABLE_TIMEOUT_MS}ms 内一直稳不住 ⇒ 直接 fail,
     * 错误信息里带上最后一次读到的值 (不静默通过, 也不无限等).
     */
    private void updateExceptionHandler(long id, String handler) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(HANDLER_STABLE_TIMEOUT_MS);
        int attempts = 0;
        String lastSeen = "<未读>";
        while (System.nanoTime() < deadline) {
            attempts++;
            awaitOutboxDispatched(id);
            blindSetHandler(id, handler);
            lastSeen = waitUntilHandlerStable(id, handler);
            if (handler.equals(lastSeen)) {
                // 回读断言 (fail-fast): handler 不是我写的值就立刻失败
                assertThat(readHandler(id))
                    .as("handler 应稳定为 %s (exceptionId=%d, 第 %d 次尝试写入)", handler, id, attempts)
                    .isEqualTo(handler);
                return;
            }
            // 被异步写覆盖 → 下一轮重写
        }
        fail(String.format(
            "无法把 exception %d 的 handler 稳定成 %s: %d ms 内尝试了 %d 次, 最后一次读到的值是 %s. "
            + "(ExceptionEscalatedEventListener 跑在 outboxExecutor 线程上, 会把 handler 改回 system_{tenantId}_{level})",
            id, handler, HANDLER_STABLE_TIMEOUT_MS, attempts, lastSeen));
    }

    /**
     * 等这条异常对应的 {@code exception.escalated} outbox 行被 dispatcher 派发完
     * (status ∉ {PENDING, PROCESSING} —— PROCESSING = 已认领、正在消费).
     * 派发完之后 dispatcher 不会重发同一行 ⇒ 不会有「更晚才
     * 落地的第二次 handler 写」. 有上限, 超时就放行 (后面的稳定窗口仍是主要守卫).
     */
    private void awaitOutboxDispatched(long id) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(OUTBOX_DISPATCH_WAIT_MS);
        while (System.nanoTime() < deadline) {
            List<EventOutbox> rows = outboxMapper.selectList(new LambdaQueryWrapper<EventOutbox>()
                .eq(EventOutbox::getEventType, "exception.escalated")
                .eq(EventOutbox::getAggregateId, String.valueOf(id)));
            // 4.9: dispatcher 认领后会把行推进到 PROCESSING，消费完成才标 DONE。
            //      所以「还在飞」的判据是 PENDING **或** PROCESSING ——
            //      只看 PENDING 会在消费还没做完时就以为派发完了 ⇒ 竞态。
            boolean inFlight = rows.stream().anyMatch(r ->
                    "PENDING".equals(r.getStatus()) || "PROCESSING".equals(r.getStatus()));
            if (!inFlight) {
                return;
            }
            sleep(HANDLER_POLL_INTERVAL_MS);
        }
    }

    /**
     * 不带乐观锁的盲写 — 一定会写到, 不会因为并发写 version 而静默 {@code Updates: 0}.
     *
     * <p>{@code update(null, wrapper)} 传的是 null entity ⇒ MyBatis-Plus 的
     * {@code OptimisticLockerInnerInterceptor} 拿不到 version 值, 直接 return,
     * 生成的 SQL 里没有 {@code AND version = ?} 条件.
     */
    private void blindSetHandler(long id, String handler) {
        dispatchExceptionMapper.update(null,
            Wrappers.<WmsDeliveryException>lambdaUpdate()
                .set(WmsDeliveryException::getHandler, handler)
                .eq(WmsDeliveryException::getId, id));
    }

    /**
     * 在观察窗口内连续回读 handler.
     *
     * @return 窗口内最后一次读到的值 — 若中途读到不等于 target 的值, 立刻返回该值
     *         (表示被异步写覆盖了, 调用方需要重写); 若整个窗口内始终等于 target,
     *         返回的就是 target.
     */
    private String waitUntilHandlerStable(long id, String target) {
        long windowStart = System.nanoTime();
        String observed = null;
        while (elapsedMillis(windowStart) < HANDLER_STABILITY_WINDOW_MS) {
            sleep(HANDLER_POLL_INTERVAL_MS);
            observed = readHandler(id);
            if (!target.equals(observed)) {
                return observed;
            }
        }
        return observed;
    }

    /** 回读 handler (行不存在时返回 null). */
    private String readHandler(long id) {
        WmsDeliveryException ex = dispatchExceptionMapper.selectById(id);
        return ex == null ? null : ex.getHandler();
    }

    private static long elapsedMillis(long startNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for handler to stabilize", e);
        }
    }

    private void cleanSlaEventsForTenant(long tenantId) {
        slaEventMapper.delete(new LambdaQueryWrapper<SlaEvent>()
            .eq(SlaEvent::getTenantId, tenantId));
    }

    /** 测试用原子计数 — 为多测例分配独立 tenantId 备用 (目前单测, 留接口). */
    @SuppressWarnings("unused")
    private static final AtomicLong TENANT_SEQ = new AtomicLong(100_000L);
}
