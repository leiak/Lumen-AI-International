package com.lumen.integration;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.common.tenant.TenantContext;
import com.lumen.cs.dto.SlaConfigDtos;
import com.lumen.cs.entity.BusinessCalendar;
import com.lumen.cs.entity.SlaConfig;
import com.lumen.cs.entity.SlaEvent;
import com.lumen.cs.mapper.BusinessCalendarMapper;
import com.lumen.cs.mapper.SlaConfigMapper;
import com.lumen.cs.mapper.SlaEventMapper;
import com.lumen.cs.service.BusinessCalendarService;
import com.lumen.cs.service.EscalationService;
import com.lumen.cs.service.HolidayService;
import com.lumen.cs.service.SlaConfigService;
import com.lumen.cs.service.SlaEventService;
import com.lumen.cs.service.impl.SlaDefaultsProvisioner;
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
import org.springframework.jdbc.core.JdbcTemplate;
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
 * <p>覆盖 6 个场景:
 * <ul>
 *   <li>HIGH severity 不超期 → 不写 sla_event, 不发 outbox</li>
 *   <li>HIGH severity 超期 → L1 → L2 升级, 写 ESCALATED + outbox</li>
 *   <li>MEDIUM severity 路由到 MEDIUM config</li>
 *   <li>L1 → L2 → L3 多级升级链 (handler 由真角色选出, 链自己走通)</li>
 *   <li>幂等: UNIQUE KEY 阻止重复 ESCALATED 写入</li>
 *   <li>空租户 → 从 tenant 0 的模板补齐默认 SLA 配置 + 工作日历 (幂等)</li>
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
 *
 * <p><b>4.11 起：升级链自己走通</b>（本 IT 不再手工改 handler）——
 * 扫描器在升级时把目标处理人选出来（租户内第一个持有对应 cs_* 角色的真人，
 * 没有真人时兜底 {@code system_{tenantId}_{level}}），
 * {@code ExceptionEscalatedEventListener} 在后台把它写回
 * {@code wms_delivery_exception.handler} ⇒ 下一轮扫描按角色还原出层级 ⇒ 链自己往上走。
 * ⇒ 4.11 之前这里用 {@code updateExceptionHandler} <b>手写</b> handler 来模拟升级，
 * 那个绕过让本 IT <b>没有复现生产场景</b>（生产写的是 {@code system_{tid}_{L2}}，
 * 老代码读不出层级），也把「上下文为空 ⇒ MP 注入 tenant_id=0」这个真 bug 放过了。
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
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private SlaDefaultsProvisioner slaDefaultsProvisioner;
    @Autowired private SlaConfigMapper slaConfigMapper;
    @Autowired private BusinessCalendarMapper businessCalendarMapper;

    /** 测试独占 tenantId. */
    private static final long TEST_TENANT = 100_999L;
    private static final String SCAN_TENANT_KEY = "100999";

    /**
     * 测试用的 cs 用户 —— 固定 id 段（990_xxx）.
     *
     * <p>⚠ 不能用 9001/9002: RbacIsolationIT 用 9001、CsCrossModuleIT 用 900_001、
     * CsExceptionListIT 用 900_002/900_003 ⇒ 全量 IT 共享同一张 sys_user 表时撞 PRIMARY
     * （Task 9 全量回归实测过一次）。
     */
    private static final long CS_SUPERVISOR_USER_ID = 990_001L;
    private static final long CS_MANAGER_USER_ID = 990_002L;
    private static final long CS_SUPERVISOR_ROLE_ID = 990_101L;
    private static final long CS_MANAGER_ROLE_ID = 990_102L;
    private static final long CS_SUPERVISOR_USER_ROLE_ID = 990_201L;
    private static final long CS_MANAGER_USER_ROLE_ID = 990_202L;

    /**
     * 测试用的真人账号名 —— <b>刻意不含 {@code cs_supervisor} / {@code cs_manager} 前缀</b>:
     * 含了就会命中存量启发式 {@code SlaLevels.fromHandlerName} ⇒ 走不到「查角色还原层级」
     * 这条新路径 ⇒ 用例就白写了。
     */
    private static final String CS_SUPERVISOR_USERNAME = "it_supervisor";
    private static final String CS_MANAGER_USERNAME = "it_manager";

    /** 低阶客服（无任何 cs_* 角色）—— 4.12 产品口径的验证载体。 */
    private static final long IT_AGENT_USER_ID = 990_003L;
    private static final String IT_AGENT_USERNAME = "it_agent";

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

        scanAsScheduler();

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

        scanAsScheduler();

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
        // ⚠ 4.11 放宽: 处理人可能是「租户内第一个持有 cs_supervisor 角色的真人」
        //   （链用例会建真人用户 it_supervisor），也可能是「没有真人时的兜底假名
        //   system_{tenantId}_{level}」—— 用例共用同一个 tenant，JUnit 不保证顺序
        //   ⇒ 只钉住「升级时带了一个非空的目标处理人」，不钉具体人名。
        assertThat(row.getPayload()).contains("\"newHandlerUsername\"");
        // ⚠ 实测 payload 是 Jackson 默认带空格的 JSON（"newHandlerUsername": "it_supervisor"）
        //   ⇒ 正则必须容忍冒号后的空白，否则会假红（4.11 Task 8 实测订正）。
        assertThat(row.getPayload()).containsPattern("\"newHandlerUsername\"\\s*:\\s*\"[^\"]+\"");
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

        scanAsScheduler();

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
    @DisplayName("L1→L2→L3: 升级后 handler 由角色选出的真人接手, 链自己走通 (无手工改 handler)")
    void escalationChain_l1ToL2ToL3() {
        seedSlaConfigs();
        createCsUsersForTenant();

        // handler=null → L1
        long exId = insertException("DAMAGE", "INVESTIGATING", null,
            LocalDateTime.now().minusDays(7));
        createdExceptionIds.add(exId);

        // ---- 第一次扫: L1 → L2, 处理人 = 主管账号 (it_supervisor) ----
        scanAsScheduler();
        awaitHandlerEquals(exId, CS_SUPERVISOR_USERNAME);

        List<SlaEvent> events = slaEventMapper.selectList(new LambdaQueryWrapper<SlaEvent>()
            .eq(SlaEvent::getTenantId, TEST_TENANT)
            .eq(SlaEvent::getExceptionId, exId));
        assertThat(events).hasSize(1);
        assertThat(events.get(0).getCurrentLevel()).isEqualTo("L1");
        assertThat(events.get(0).getPayload()).contains("\"toLevel\"", "L2");

        // ---- 第二次扫: handler = it_supervisor ⇒ 按角色还原成 L2 ⇒ 升级到 L3, 处理人 = it_manager ----
        scanAsScheduler();
        awaitHandlerEquals(exId, CS_MANAGER_USERNAME);

        events = slaEventMapper.selectList(new LambdaQueryWrapper<SlaEvent>()
            .eq(SlaEvent::getTenantId, TEST_TENANT)
            .eq(SlaEvent::getExceptionId, exId)
            .orderByAsc(SlaEvent::getCurrentLevel));
        assertThat(events).hasSize(2);
        assertThat(events.get(0).getCurrentLevel()).isEqualTo("L1");
        assertThat(events.get(1).getCurrentLevel()).isEqualTo("L2");
        assertThat(events.get(1).getPayload()).contains("\"toLevel\"", "L3");

        // ---- 第三次扫: handler = it_manager ⇒ 按角色还原成 L3 ⇒ config HIGH/L3 的
        //      escalate_to_level = null ⇒ 不再升级（下面 hasSize(2) 是在「确实到 L3 不升级」
        //      这个前提下成立的, 而不是碰巧被 UNIQUE KEY 挡下来）----
        scanAsScheduler();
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

        // 连扫 3 次: 同一层只会写 1 条 ESCALATED + 1 条 outbox;
        // 后台 listener 若已把 handler 写回, 链会自己升到下一层 ⇒ 总行数可能是 1 或 2。
        scanAsScheduler();
        scanAsScheduler();
        scanAsScheduler();

        List<SlaEvent> events = slaEventMapper.selectList(new LambdaQueryWrapper<SlaEvent>()
            .eq(SlaEvent::getTenantId, TEST_TENANT)
            .eq(SlaEvent::getExceptionId, exId)
            .eq(SlaEvent::getEventType, "ESCALATED"));
        assertThat(events).isNotEmpty();
        // 幂等的真正含义: 同一个 (exception_id, event_type, current_level) 永远只有一行
        // (UNIQUE KEY uk_exception_event_target 的职责) ⇒ 3 次扫描不会在同一层上重复写。
        // ⚠ 不能断言「一共只有 1 行」—— 链会自己往上走 (L1 → L2)，走没走到取决于
        //   后台 listener 有没有赶在第 2 次扫之前把 handler 写回去 ⇒ 行数不确定。
        assertThat(events.stream().map(SlaEvent::getCurrentLevel).distinct().count())
            .as("同一个 current_level 不应出现两行")
            .isEqualTo(events.size());

        // outbox 与 ESCALATED 一一对应: 每次「真升级」发一条, 同一层重复扫不发
        // (两者在同一个事务里写 ⇒ 原子)。
        List<EventOutbox> outboxes = outboxMapper.selectList(new LambdaQueryWrapper<EventOutbox>()
            .eq(EventOutbox::getEventType, "exception.escalated")
            .eq(EventOutbox::getAggregateId, String.valueOf(exId)));
        assertThat(outboxes)
            .as("outbox 行数应等于 ESCALATED 行数 (每次升级发一条, 重复扫不发)")
            .hasSameSizeAs(events);
    }

    @Test
    @DisplayName("provisioner: 空租户 → 从 tenant 0 的模板复制一份, 且重复调用幂等")
    void provisioner_copiesDefaultsFromTemplateTenant() {
        long freshTenant = 100_998L;

        // ⚠ 调用时上下文是 TEST_TENANT (100999) —— 这正是「上下文被二次注入」的陷阱场景:
        //   若补齐器不关掉租户拦截器, 「这个租户有没有配置」会变成
        //   tenant_id=100998 AND tenant_id=100999 ⇒ 永远零行 ⇒ 每轮都重复复制 ⇒ 撞 UNIQUE 键。
        //   连调两次 ⇒ 第二次必须一行都不新增 (幂等)。
        slaDefaultsProvisioner.ensureDefaults(freshTenant);
        slaDefaultsProvisioner.ensureDefaults(freshTenant);

        // 断言时上下文必须是 freshTenant, 否则 MP 注入 tenant_id=0 ⇒ 读到 0 行
        TenantContext.set(freshTenant);
        List<SlaConfig> configs = slaConfigMapper.selectList(new LambdaQueryWrapper<SlaConfig>()
            .eq(SlaConfig::getTenantId, freshTenant));
        assertThat(configs)
            .as("tenant 0 有 9 条 SLA 配置模板 (3 severity × 3 level); 调两次仍应是 9 条 (幂等)")
            .hasSize(9);
        assertThat(configs).allSatisfy(c -> assertThat(c.getTenantId()).isEqualTo(freshTenant));

        List<BusinessCalendar> calendar = businessCalendarMapper.selectList(
            new LambdaQueryWrapper<BusinessCalendar>()
                .eq(BusinessCalendar::getTenantId, freshTenant));
        assertThat(calendar)
            .as("tenant 0 有 5 条工作日历模板 (周一至周五 09:00-18:00); 调两次仍应是 5 条 (幂等)")
            .hasSize(5);

        // 清理: 别把测试租户的行留给后面的用例
        // ⚠ 上下文必须设成 freshTenant —— 否则 MP 注入 tenant_id=TEST_TENANT
        //   ⇒ WHERE 变成 tenant_id=100998 AND tenant_id=100999 ⇒ 删不掉 (静默无效)
        TenantContext.set(freshTenant);
        slaConfigMapper.delete(new LambdaQueryWrapper<SlaConfig>()
            .eq(SlaConfig::getTenantId, freshTenant));
        businessCalendarMapper.delete(new LambdaQueryWrapper<BusinessCalendar>()
            .eq(BusinessCalendar::getTenantId, freshTenant));
        TenantContext.set(TEST_TENANT);
    }

    @Test
    @DisplayName("4.12: 低阶客服接手已达 L2 的工单 ⇒ 层级不回落, 链继续升到 L3")
    void lowTierTakeover_afterL2_escalatesToL3() {
        seedSlaConfigs();
        createCsUsersForTenant();

        long exId = insertException("DAMAGE", "INVESTIGATING", null,
            LocalDateTime.now().minusDays(7));
        createdExceptionIds.add(exId);

        // L1 → L2, handler 落到主管账号
        scanAsScheduler();
        awaitHandlerEquals(exId, CS_SUPERVISOR_USERNAME);

        // 低阶客服接手：有账号但无 cs_* 角色 ⇒ 4.11 口径会把它读回 L1 ⇒ 卡死；
        // 4.12 口径按历史最高层保持 L2 ⇒ 下一轮仍能升到 L3。
        jdbcTemplate.update("UPDATE wms_delivery_exception SET handler = ? WHERE id = ?",
            IT_AGENT_USERNAME, exId);
        assertThat(readHandler(exId)).isEqualTo(IT_AGENT_USERNAME);

        scanAsScheduler();
        awaitHandlerEquals(exId, CS_MANAGER_USERNAME);

        List<SlaEvent> events = slaEventMapper.selectList(new LambdaQueryWrapper<SlaEvent>()
            .eq(SlaEvent::getTenantId, TEST_TENANT)
            .eq(SlaEvent::getExceptionId, exId)
            .eq(SlaEvent::getEventType, "ESCALATED")
            .orderByAsc(SlaEvent::getCurrentLevel));
        assertThat(events).hasSize(2);
        assertThat(events.get(0).getCurrentLevel()).isEqualTo("L1");
        assertThat(events.get(1).getCurrentLevel()).isEqualTo("L2");

        List<EventOutbox> outboxes = outboxMapper.selectList(new LambdaQueryWrapper<EventOutbox>()
            .eq(EventOutbox::getEventType, "exception.escalated")
            .eq(EventOutbox::getAggregateId, String.valueOf(exId)));
        assertThat(outboxes).hasSize(2);
    }

    // ================================================================
    // helpers
    // ================================================================

    /**
     * 建两个真实的 cs 用户（主管 + 经理）并授予对应角色.
     *
     * <p>用 JDBC 直插而不是走 {@code POST /users}: 用户创建流程本身已有
     * {@code UserController} 的覆盖, 本轮要验的是「角色 ⇒ 层级」的映射.
     *
     * <p>⚠ {@code sys_user.id} / {@code sys_role.id} / {@code sys_user_role.id} 都不是自增 ⇒ 必须自己给 id;
     * ⚠ {@code sys_user_role} 没有 {@code deleted} 列 ⇒ 别写它;
     * ⚠ {@code sys_user.username} 租户内唯一 ⇒ {@code INSERT IGNORE} 撞键就跳过（幂等）。
     */
    private void createCsUsersForTenant() {
        jdbcTemplate.update(
            "INSERT IGNORE INTO sys_role (id, tenant_id, code, name, status, created_at, updated_at, deleted, version) "
                + "VALUES (?, ?, ?, ?, 1, NOW(), NOW(), 0, 0)",
            CS_SUPERVISOR_ROLE_ID, TEST_TENANT, "cs_supervisor", "客服主管");
        jdbcTemplate.update(
            "INSERT IGNORE INTO sys_role (id, tenant_id, code, name, status, created_at, updated_at, deleted, version) "
                + "VALUES (?, ?, ?, ?, 1, NOW(), NOW(), 0, 0)",
            CS_MANAGER_ROLE_ID, TEST_TENANT, "cs_manager", "客服经理");

        jdbcTemplate.update(
            "INSERT IGNORE INTO sys_user (id, tenant_id, username, password_hash, status, created_at, updated_at, deleted, version) "
                + "VALUES (?, ?, ?, ?, 1, NOW(), NOW(), 0, 0)",
            CS_SUPERVISOR_USER_ID, TEST_TENANT, CS_SUPERVISOR_USERNAME, "{noop}it-test-only");
        jdbcTemplate.update(
            "INSERT IGNORE INTO sys_user (id, tenant_id, username, password_hash, status, created_at, updated_at, deleted, version) "
                + "VALUES (?, ?, ?, ?, 1, NOW(), NOW(), 0, 0)",
            CS_MANAGER_USER_ID, TEST_TENANT, CS_MANAGER_USERNAME, "{noop}it-test-only");
        // 低阶客服：有账号但不授任何 cs_* 角色 ⇒ resolver 按 handler 判成 L1
        jdbcTemplate.update(
            "INSERT IGNORE INTO sys_user (id, tenant_id, username, password_hash, status, created_at, updated_at, deleted, version) "
                + "VALUES (?, ?, ?, ?, 1, NOW(), NOW(), 0, 0)",
            IT_AGENT_USER_ID, TEST_TENANT, IT_AGENT_USERNAME, "{noop}it-test-only");

        jdbcTemplate.update(
            "INSERT IGNORE INTO sys_user_role (id, user_id, role_id, tenant_id, created_at) VALUES (?, ?, ?, ?, NOW())",
            CS_SUPERVISOR_USER_ROLE_ID, CS_SUPERVISOR_USER_ID, CS_SUPERVISOR_ROLE_ID, TEST_TENANT);
        jdbcTemplate.update(
            "INSERT IGNORE INTO sys_user_role (id, user_id, role_id, tenant_id, created_at) VALUES (?, ?, ?, ?, NOW())",
            CS_MANAGER_USER_ROLE_ID, CS_MANAGER_USER_ID, CS_MANAGER_ROLE_ID, TEST_TENANT);
    }

    /**
     * 以「调度线程」的形态扫描: <b>扫描期间</b> TenantContext 是空的 ⇒ 扫描器必须自己设上下文.
     *
     * <p>4.11 之前这个 IT 一直带着 TEST_TENANT 的上下文调用 scan() ⇒ 调度线程上
     * 「上下文为空 ⇒ MP 注入 tenant_id=0」这个真 bug 根本没被触到 ⇒ IT 绿而生产不绿。
     *
     * <p>⚠ 扫完必须<b>恢复</b>上下文: {@link #readHandler} 走
     * {@code dispatchExceptionMapper.selectById} ⇒ 租户拦截器会注入 {@code tenant_id = <上下文>}
     * ⇒ 上下文为空时回读恒为 null ⇒ 后面所有断言会假失败。
     */
    private void scanAsScheduler() {
        TenantContext.clear();
        try {
            escalationService.scan();
        } finally {
            TenantContext.set(TEST_TENANT);
        }
    }

    /**
     * 等 handler 被后台 listener 写成目标值（<b>只读等待, 不写</b>）.
     *
     * <p>写入方是 {@code ExceptionEscalatedEventListener}（跑在 dispatcher 的 outboxExecutor 线程上）
     * ⇒ 必须等, 不能假设扫完就写好了。
     */
    private void awaitHandlerEquals(long id, String expected) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(HANDLER_STABLE_TIMEOUT_MS);
        String last = "<未读>";
        while (System.nanoTime() < deadline) {
            awaitOutboxDispatched(id);
            last = readHandler(id);
            if (expected.equals(last)) {
                return;
            }
            sleep(HANDLER_POLL_INTERVAL_MS);
        }
        fail(String.format(
            "exception %d 的 handler 期望 %s, 实际 %s (%d ms 内没等到)"
                + ". (listener 在 dispatcher 的 outboxExecutor 线程上写, 轮询周期默认 2000ms)",
            id, expected, last, HANDLER_STABLE_TIMEOUT_MS));
    }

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

    /** 回读 handler (行不存在时返回 null). */
    private String readHandler(long id) {
        WmsDeliveryException ex = dispatchExceptionMapper.selectById(id);
        return ex == null ? null : ex.getHandler();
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
