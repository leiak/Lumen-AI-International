package com.lumen.integration;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.outbox.EventOutbox;
import com.lumen.extension.outbox.EventOutboxMapper;
import com.lumen.extension.outbox.OutboxDispatcher;
import com.lumen.extension.outbox.OutboxStaleProcessingReaper;
import com.lumen.extension.outbox.OutboxStatus;
import com.lumen.extension.outbox.events.CountryStateChangedEvent;
import org.apache.ibatis.annotations.Update;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * 迭代 4.9「outbox 投递语义」的端到端验收 IT。
 *
 * <p>8 条用例（规格 §4.1 的 5 条 + 本计划补的 3 条）:
 * <ol>
 *   <li>{@code publish_doesNotDeliverSynchronously} —— <b>publish 不再直发</b>
 *       （4.9 之前 publish 末尾会当场 {@code publishEvent} 一次 ⇒ 同一个事件被消费两次）。</li>
 *   <li>{@code dispatch_deliversExactlyOnce} —— 手工 dispatch 一次 ⇒ 恰好投递 1 次 + 行变 DONE。</li>
 *   <li>{@code businessTransactionRollback_listenerNeverCalled} —— <b>本轮最该有的一条</b>：
 *       业务事务回滚 ⇒ outbox 行一起回滚 ⇒ listener 一次都没被调用
 *       ⇒ 「重复计费」的成因被直接堵死。</li>
 *   <li>{@code consumerThrows_rowRetriesThenDeadLetters} —— 消费抛异常 ⇒ {@code retry_count+1}、
 *       {@code last_error} 非空、退避生效；再失败一次 ⇒ {@code DEAD_LETTER}
 *       （<b>前提</b>: 本用例先把这一行的 {@code max_retries} 调成 2 ——
 *       默认 {@code max_retries=3} 时第 2 次失败只是再退避一档，<b>不会</b>进死信）。</li>
 *   <li>{@code listenerSwallowsException_rowStillMarkedDone} —— <b>回归护栏</b>：
 *       内部 catch 吞异常的 listener ⇒ 行照样被标 {@code DONE}（记录现状）。</li>
 *   <li>{@code staleProcessingRowIsReclaimed} —— 卡在 {@code PROCESSING} 的行被回收任务退回 PENDING。</li>
 *   <li>{@code unknownEventType_isRecordedAsFailure} —— 毒丸消息直接记失败，<b>不进消费阶段</b>。</li>
 *   <li>{@code claim_refreshesUpdatedAt_withDbClock} —— 认领后 {@code updated_at} 被刷成 <b>DB 时钟</b>，
 *       且这条刷新<b>只能</b>来自 MySQL 的 {@code ON UPDATE CURRENT_TIMESTAMP}
 *       （全仓库唯一一处依赖它的地方）。</li>
 * </ol>
 *
 * <p>后台 @Scheduled poller 被 {@code lumen.outbox.enabled=false} 关掉 ⇒ <b>投递源唯一</b>,
 * 失败模式可复现; 但「行是否已到期」仍取决于墙钟 —— {@code next_retry_at} 是
 * <b>秒精度</b>的 {@code DATETIME}, 而 publish 写进去的是 {@code occurredAt}
 * （JVM 时钟、带纳秒）⇒ MySQL <b>四舍五入</b> ⇒ 小数部分 ≥ 0.5 时那一行会被存成
 * 「下一秒」⇒ publish 之后最长 0.5 秒内它<b>不是到期行</b>
 * ⇒ 每个<b>需要派发</b>的用例（case2 / case4 / case5 / case7）都用自己的
 * {@link #pullBack(Long)} 把 {@code next_retry_at} 拨到 1 天前。
 * （case1 根本不派发; case3 的行随业务事务回滚了 ⇒ 没有行可拨;
 *  case6 走的是回收任务; case8 直接调 mapper 认领 ⇒ 这 4 条都不需要拨。）
 *
 * <p>⚠ 这个开关是<b>基类 {@link IntegrationBase} 统一设的</b>（Task 5 门禁 2 的修复）：
 * {@code t_event_outbox} 是<b>所有 IT 共享</b>的表, 而候选查询
 * {@code selectPendingBatch} 既不带 tenant 过滤也不带 IT 隔离 ⇒
 * <b>任何</b>上下文的后台 poller 都会抢<b>别的 IT</b>的行, 并把事件发布到
 * <b>它自己那个上下文</b> ⇒ 被抢那一行所在 IT 的 listener 收不到 ⇒ 断言变假红。
 * ⇒ 统一在基类关掉; 只有 {@code CsEscalationIT} / {@code OrderBillingAccrualIT}
 * 两个上下文显式打开, 而它们在各自类结束后就被 {@code @DirtiesContext(AFTER_CLASS)}
 * 关掉 ⇒ 与本 IT 不重叠（failsafe 串行跑 IT 类）。
 *
 * <p><b>⚠️ {@code t_event_outbox} 是所有 IT 共享的表</b> —— 手工
 * {@code dispatch()} 会把表里所有到期的 PENDING 行都捞出来消费 ⇒
 * ① 断言必须按 {@code countryId} 过滤;
 * ② 候选查询是 {@code ORDER BY next_retry_at, id LIMIT 50} ⇒ 别的 IT 留下的
 * <b>更早</b>的到期行会把我们的行挤出这一批。
 * ⇒ 所以每个<b>需要派发</b>的用例都先 {@link #pullBack(Long)} 把自己的行拨到 1 天前
 * （⇒ 一定到期 + 一定排第一），再 dispatch; 循环只是兜底。
 */
@Import({OutboxTestListener.class, OutboxRetryFailingListener.class, OutboxSwallowingListener.class})
@TestPropertySource(properties = "lumen.outbox.enabled=false")
@DisplayName("Outbox 投递语义 IT (4.9)")
class OutboxDeliverySemanticsIT extends IntegrationBase {

    @Autowired EventBus eventBus;
    @Autowired EventOutboxMapper outboxMapper;
    @Autowired OutboxDispatcher dispatcher;
    @Autowired OutboxStaleProcessingReaper reaper;
    @Autowired OutboxTestListener listener;
    @Autowired OutboxRetryFailingListener failingListener;
    @Autowired OutboxSwallowingListener swallowingListener;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired PlatformTransactionManager txManager;

    @BeforeEach
    void setUp() {
        listener.clear();
        failingListener.setShouldFail(false);
        failingListener.setCallCount(0);
        swallowingListener.setShouldThrow(false);
        // ⚠ 必须清: 本 bean 是顶层 @Component ⇒ 会被扫描进**每一个** IT 上下文,
        // 而本 IT 的 dispatch() 会捞走**别的 IT**留下的到期行 ⇒ 那些事件也会打到
        // 本上下文的这个 listener 上 ⇒ 不清的话, 上一个用例留下的记录会污染下一个用例。
        swallowingListener.clear();
        TenantContext.set(1L);
    }

    @AfterEach
    void tearDown() {
        failingListener.setShouldFail(false);
        swallowingListener.setShouldThrow(false);
        TenantContext.clear();
    }

    // ================================================================
    // Case 1: publish 不再直发
    // ================================================================

    @Test
    @DisplayName("case1: publish 不再直发 —— listener 收到 0 次, 行仍是 PENDING")
    void publish_doesNotDeliverSynchronously() {
        long countryId = randomCountryId();

        publish(countryId);

        // 等 500ms 排除「publish 路径是异步、只是还没到」的竞态
        sleep(500);

        assertThat(listener.getReceived())
                .as("4.9: EventBus.publish 只写表, 不再当场 publishEvent")
                .noneMatch(e -> e.getCountryId().equals(countryId));
        assertThat(findRows(countryId))
                .as("行还在, 等 dispatcher 来投")
                .hasSize(1);
        assertThat(findRows(countryId).get(0).getStatus())
                .as("publish 之后这一行必须仍是 PENDING —— 直发已删, 唯一的投递源是 dispatcher")
                .isEqualTo(OutboxStatus.PENDING.name());
    }

    // ================================================================
    // Case 2: 恰好一次
    // ================================================================

    @Test
    @DisplayName("case2: 一次 dispatch ⇒ 恰好投递一次 + 行变 DONE")
    void dispatch_deliversExactlyOnce() {
        long countryId = randomCountryId();

        publish(countryId);
        EventOutbox row = findRow(countryId);

        dispatchUntilDone(row.getId());

        List<CountryStateChangedEvent> mine = listener.getReceived().stream()
                .filter(e -> e.getCountryId().equals(countryId))
                .toList();
        assertThat(mine)
                .as("4.9: 唯一投递路径 ⇒ 恰好一次")
                .hasSize(1);

        EventOutbox after = outboxMapper.selectById(row.getId());
        assertThat(after.getStatus())
                .as("消费成功 ⇒ 行必须落到终态 DONE")
                .isEqualTo(OutboxStatus.DONE.name());
        assertThat(after.getProcessedAt())
                .as("DONE 的行必须写上 processed_at —— 否则无法审计「什么时候消费完的」")
                .isNotNull();
    }

    // ================================================================
    // Case 3: 业务事务回滚 ⇒ listener 一次都没被调用
    // ================================================================

    @Test
    @DisplayName("case3: 业务事务回滚 ⇒ outbox 行也回滚 ⇒ listener 一次都没被调用")
    void businessTransactionRollback_listenerNeverCalled() {
        long countryId = randomCountryId();

        // 事务里 publish 之后抛异常 ⇒ 整个事务（含 outbox 行）回滚
        try {
            new TransactionTemplate(txManager).executeWithoutResult(status -> {
                eventBus.publish(new CountryStateChangedEvent(1L, countryId, "DRAFT", "ACTIVE", 1L));
                throw new IllegalStateException("boom —— 触发业务事务回滚");
            });
            throw new AssertionError("业务事务本该回滚并抛出");
        } catch (IllegalStateException expected) {
            // 预期中的回滚
        }

        assertThat(findRows(countryId))
                .as("outbox 行跟着业务事务一起回滚了")
                .isEmpty();

        // 即使之后有 dispatch, 也没有行可投 ⇒ listener 依然一次都没被调用。
        // ⚠ 手工 dispatch() 是**同步**的（会等到这一批消费完并记账才返回）
        // ⇒ 这里不需要再 sleep 等「异步 listener 到达」。
        dispatcher.dispatch();

        assertThat(listener.getReceived())
                .as("孤儿提单的成因被堵死: 业务回滚 ⇒ 没有任何消费发生")
                .noneMatch(e -> e.getCountryId().equals(countryId));
    }

    // ================================================================
    // Case 4: 消费失败 ⇒ 重试 ⇒ 死信
    // ================================================================

    /**
     * <p><b>⚠ 共享表副作用</b>: 本用例把 {@link OutboxRetryFailingListener} 的失败开关打开，
     * 而手工 {@code dispatch()} 会把共享表里<b>所有</b>到期的 PENDING 行都捞出来消费
     * ⇒ <b>别的 IT 留下的行</b>也会在本上下文里被这个「必定失败的 listener」消费
     * ⇒ 它们的 {@code retry_count} 被 +1、{@code last_error} 被追加、
     * 甚至可能被推进 {@code DEAD_LETTER}。
     */
    @Test
    @DisplayName("case4: 消费抛异常 ⇒ retry_count+1 + last_error + 退避 ⇒ 再失败进 DEAD_LETTER"
            + "（用例把 max_retries 调成 2 之后）")
    void consumerThrows_rowRetriesThenDeadLetters() {
        long countryId = randomCountryId();
        publish(countryId);
        EventOutbox row = findRow(countryId);

        failingListener.setShouldFail(true);
        try {
            // ---- 第 1 次失败: 退回 PENDING + 退避 ----
            dispatchUntilAttempted(row.getId(), 1);

            EventOutbox after = outboxMapper.selectById(row.getId());
            assertThat(after.getStatus())
                    .as("消费失败不能标 DONE —— 必须退回 PENDING 等重投")
                    .isEqualTo(OutboxStatus.PENDING.name());
            assertThat(after.getRetryCount())
                    .as("失败必须被计数 —— 否则毒事件会无限重投、永不进死信")
                    .isEqualTo(1);
            assertThat(after.getLastError())
                    .as("失败原因要留下来给运维看")
                    .isNotBlank()
                    .contains("simulated listener failure");
            assertThat(after.getNextRetryAt())
                    .as("退避表第 1 级 = 30 秒")
                    .isAfter(LocalDateTime.now().plusSeconds(20));

            // ---- 第 2 次失败: max_retries=2 ⇒ DEAD_LETTER ----
            // ⚠ 默认 max_retries=3 ⇒ 第 2 次失败只会再退避一档（120s）, 不会进死信
            // ⇒ 必须先把这一行的 max_retries 调成 2, 第 2 次失败才够到死信门槛。
            jdbcTemplate.update("UPDATE t_event_outbox SET max_retries = 2 WHERE id = ?", row.getId());
            dispatchUntilAttempted(row.getId(), 2);

            EventOutbox dead = outboxMapper.selectById(row.getId());
            assertThat(dead.getStatus())
                    .as("retry_count 达到 max_retries(=2) ⇒ 进死信, 不再重投")
                    .isEqualTo(OutboxStatus.DEAD_LETTER.name());
            assertThat(dead.getRetryCount())
                    .as("死信行必须留下确切的失败次数")
                    .isEqualTo(2);
        } finally {
            failingListener.setShouldFail(false);
        }
    }

    // ================================================================
    // Case 5: 回归护栏 —— 内部吞异常的 listener ⇒ 行照样 DONE
    // ================================================================

    @Test
    @DisplayName("case5: 回归护栏 —— listener 内部吞异常 ⇒ 行照样被标 DONE")
    void listenerSwallowsException_rowStillMarkedDone() {
        long countryId = randomCountryId();
        publish(countryId);
        EventOutbox row = findRow(countryId);

        swallowingListener.setShouldThrow(true);
        try {
            dispatchUntilDone(row.getId());
        } finally {
            swallowingListener.setShouldThrow(false);
        }

        EventOutbox after = outboxMapper.selectById(row.getId());
        assertThat(swallowingListener.getReceived().stream()
                .filter(e -> e.getCountryId().equals(countryId))
                .toList())
                .as("吞异常的 listener 确实被本用例这一行调用到（且只被调用 1 次）")
                .hasSize(1);
        assertThat(after.getStatus())
                .as("⚠️ 现状: 异常被 listener 内部吞掉 ⇒ dispatcher 以为成功 ⇒ 行标 DONE。"
                        + "重试链路覆盖不到这一类 listener —— 这条用例就是用来提醒这件事的")
                .isEqualTo(OutboxStatus.DONE.name());
    }

    // ================================================================
    // Case 6: 卡在 PROCESSING 的行会被回收
    // ================================================================

    /**
     * <p><b>⚠ 共享表副作用</b>: {@code reclaimStaleProcessing} 是一条<b>全表</b>的 UPDATE
     * ⇒ 它会把共享表里<b>所有</b>陈旧的 {@code PROCESSING} 行都 {@code retry_count+1}
     * ⇒ 别的 IT 留下的陈旧行也会被顺带 bump（本 IT 只断言自己那一行）。
     */
    @Test
    @DisplayName("case6: 卡在 PROCESSING 的行被回收任务退回 PENDING, 且记一次失败")
    void staleProcessingRowIsReclaimed() {
        long countryId = randomCountryId();
        publish(countryId);
        EventOutbox row = findRow(countryId);

        // 模拟「进程崩在认领成功与记账完成之间」: 行停在 PROCESSING,
        // updated_at 是 5 分钟前 (判龄阈值 120 秒 ⇒ 已过期)。
        jdbcTemplate.update(
                "UPDATE t_event_outbox SET status = 'PROCESSING', updated_at = DATE_SUB(NOW(), INTERVAL 5 MINUTE) WHERE id = ?",
                row.getId());

        reaper.reclaimStaleProcessing();

        EventOutbox after = outboxMapper.selectById(row.getId());
        assertThat(after.getStatus())
                .as("卡住的行必须被退回 PENDING, 否则这个事件永远投不出去")
                .isEqualTo(OutboxStatus.PENDING.name());
        // 4.9 实施期补强: 回收 = 「这次投递确实失败过一次」⇒ retry_count +1
        //   (否则毒事件会无限重投、永不进 DEAD_LETTER —— 见 Task 1 偏差记录第 1 条)。
        assertThat(after.getRetryCount())
                .as("回收必须记一次失败, 否则毒事件无限重投且永远进不了死信")
                .isEqualTo(1);
        // 回收时补 last_error ⇒ 由回收器打进 DEAD_LETTER 的行不是「没有原因的死信」。
        assertThat(after.getLastError())
                .as("回收必须写明原因")
                .contains("reclaimed");
    }

    // ================================================================
    // Case 7: 毒丸消息
    // ================================================================

    /**
     * <p><b>⚠ 共享表副作用</b>: 手工 {@code dispatch()} 会把共享表里<b>所有</b>到期的
     * PENDING 行都捞出来消费 ⇒ <b>别的 IT 留下的行</b>会在本上下文里被消费掉
     * （它们的 listener 是本上下文的 bean）⇒ 别的 IT 若还在等自己的行被投递, 会等不到。
     */
    @Test
    @DisplayName("case7: 未注册的事件类型 ⇒ 直接记失败, 不进消费阶段")
    void unknownEventType_isRecordedAsFailure() {
        long countryId = randomCountryId();
        publish(countryId);
        EventOutbox row = findRow(countryId);

        jdbcTemplate.update("UPDATE t_event_outbox SET event_type = 'no.such.event.type' WHERE id = ?",
                row.getId());

        dispatchUntilAttempted(row.getId(), 1);

        EventOutbox after = outboxMapper.selectById(row.getId());
        assertThat(after.getStatus())
                .as("毒丸消息失败后要退回 PENDING 重投（还没到 max_retries）")
                .isEqualTo(OutboxStatus.PENDING.name());
        assertThat(after.getRetryCount())
                .as("毒丸消息也必须被计数 —— 否则它会无限重投")
                .isEqualTo(1);
        assertThat(after.getLastError())
                .as("毒丸消息要留下「事件类型没注册」这个根因")
                .contains("Unknown event type");
        assertThat(listener.getReceived())
                .as("毒丸消息不该进消费阶段")
                .noneMatch(e -> e.getCountryId().equals(countryId));
    }

    // ================================================================
    // Case 8: 认领会把 updated_at 刷成 DB 时钟
    // ================================================================

    /**
     * 断言两件事:
     * <ol>
     *   <li><b>行为</b>: 认领之后 {@code updated_at} 被刷成 <b>DB 的当前时间</b>;</li>
     *   <li><b>机制</b>: 认领语句里<b>没有</b>显式写 {@code updated_at}
     *       ⇒ 这次刷新<b>只能</b>来自 MySQL 的 {@code ON UPDATE CURRENT_TIMESTAMP}
     *       ⇒ 回收判龄（{@code updated_at} vs {@code NOW()}）才真的是「两边同源」。</li>
     * </ol>
     */
    @Test
    @DisplayName("case8: 认领后 updated_at 被刷成 DB 当前时间, 且靠的是 ON UPDATE CURRENT_TIMESTAMP")
    void claim_refreshesUpdatedAt_withDbClock() throws NoSuchMethodException {
        long countryId = randomCountryId();
        publish(countryId);
        EventOutbox row = findRow(countryId);

        // 把 updated_at 拨到 1 小时前 —— 这样「认领后 updated_at 变了」就**只能**解释成
        // MySQL 的 ON UPDATE CURRENT_TIMESTAMP 生效了
        // (行被 insert 时 updated_at 由 MyMetaObjectHandler 填的是 JVM 时钟, 且此刻已是 1 小时前)。
        jdbcTemplate.update(
                "UPDATE t_event_outbox SET updated_at = DATE_SUB(NOW(), INTERVAL 1 HOUR) WHERE id = ?",
                row.getId());
        EventOutbox before = outboxMapper.selectById(row.getId());
        assertThat(before.getUpdatedAt())
                .as("前置条件: updated_at 必须先被拨到过去")
                .isBefore(LocalDateTime.now().minusMinutes(30));

        // 认领 —— claimForProcessing 只改 status, **不显式写 updated_at**
        // ⇒ MySQL 的 ON UPDATE CURRENT_TIMESTAMP 应当把它刷成 DB 时钟。
        // ⚠ 认领要带**候选快照版本**（4.9 round 5 起是双参签名）⇒ 用上面刚查出来的
        //    before.getVersion()（这一行的版本, 此刻应当是 0）。
        assertThat(outboxMapper.claimForProcessing(row.getId(), before.getVersion()))
                .as("认领必须成功（rowsAffected==1）—— 否则后面关于 updated_at 的断言都无意义")
                .isEqualTo(1);

        EventOutbox after = outboxMapper.selectById(row.getId());
        // 锚点取 **DB 自己的** NOW() ⇒ 「当前时间」比的是 DB 时钟, 而不是 JVM 时钟
        // （两者在同一台机器上取值几乎相同 ⇒ 只比 JVM 时钟的话,
        //   「把 claimForProcessing 改成显式写 updated_at = #{jvmNow}」这种改动照样绿）。
        LocalDateTime dbNow = jdbcTemplate.queryForObject("SELECT NOW()", LocalDateTime.class);
        // ⚠ 口径: 默认的 **testcontainers** 路径下, MySQL 容器 @@system_time_zone = UTC
        //   ⇒ 与 JVM 的 UTC 同源; 但复用 docker-compose.test.yml 起的容器时 DB 侧是 +08:00
        //   ⇒ 那条路径下两边**不同源**（本用例的「前置条件」断言也会因 8 小时错位而失败）。
        assertThat(after.getUpdatedAt())
                .as("认领后 updated_at 必须被刷成 DB 的当前时间 (ON UPDATE CURRENT_TIMESTAMP)"
                        + " —— ⚠ 本机 JVM 时钟与 DB 时钟**同源**（JVM 默认时区 = UTC —— "
                        + "IntegrationBase 的静态块里有 TimeZone.setDefault(UTC); "
                        + "MySQL 容器 @@system_time_zone = UTC ⇒ NOW() == UTC_TIMESTAMP()）"
                        + " ⇒ 只比「时钟来源」是分不出来的 ⇒ 真正的护栏是**下面那条结构性断言**")
                .isCloseTo(dbNow, within(5, ChronoUnit.SECONDS));

        // 结构性断言: 认领的 SQL **不得**显式写 updated_at ——
        // 刷新必须来自 MySQL 的 ON UPDATE CURRENT_TIMESTAMP (DB 时钟)。
        // 少了这条, 「把 claimForProcessing 改成显式写 JVM 时钟」这种改动不会被任何用例抓到。
        Update claimSql = EventOutboxMapper.class
                .getMethod("claimForProcessing", Long.class, Integer.class)
                .getAnnotation(Update.class);
        assertThat(claimSql)
                .as("claimForProcessing 必须带 @Update 注解 (反射读它的 SQL)")
                .isNotNull();
        // ⚠ MyBatis 的 @Update.value() 是 String[]（一条注解可以写多条语句）⇒ 要拼起来看
        String claimSqlText = String.join(";\n", claimSql.value());
        // sanity 锚点: 拼出来的必须**确实是认领那句 SQL** ——
        // 否则 @Update.value() 万一变成空数组, 拼出来是 "" ⇒ 下面那条 doesNotContain
        // 会**恒绿**（什么都拦不住）⇒ 这条断言把「读到了真的 SQL」钉住。
        // ⚠ 锚点用的是认领独有的那半句 (mapper 里另外 4 条语句都不含它):
        //   markDone = SET status = 'DONE' / markFailed = SET status = #{status} /
        //   reclaimStaleProcessing = SET status = CASE WHEN … ⇒ 都区分不开「读到的是哪一条」。
        assertThat(claimSqlText.toUpperCase(Locale.ROOT))
                .as("拼出来的必须确实是认领那句 SQL（含 SET STATUS = 'PROCESSING'）"
                        + " —— 否则下面的 doesNotContain 会恒绿")
                .contains("SET STATUS = 'PROCESSING'");
        // ⚠ 这里的严格版是**刻意保守**: 宁可误红不可漏红 ——
        // `updated_at = NOW()` 其实也是 DB 时钟、语义等价, 但本断言会一并拦下;
        // 那属于「要重新讨论」的改动（讨论清楚了再把这条放宽），
        // 而不是可以在没讨论的情况下悄悄放行的改动。
        assertThat(claimSqlText.toUpperCase(Locale.ROOT))
                .as("认领语句不得显式写 updated_at —— 否则会写进 JVM 时钟, 破坏回收判龄的「两边同源」")
                .doesNotContain("UPDATED_AT");
    }

    // ================================================================
    // helpers
    // ================================================================

    /**
     * 随机 countryId —— 必须落在 [1, 10^12]（{@code Math.floorMod} 保证非负, 再 +1 避开 0）。
     *
     * <p><b>为什么是 10^12</b>: {@code aggregate_id} 是 {@code VARCHAR(64)} ⇒ 放得下;
     * 取值空间越大 ⇒ 与真实国家主键撞车的概率越低 ⇒ {@link #findRow(long)} 的
     * {@code hasSize(1)} 越不容易被「上一轮遗留的同 countryId 行」硬失败。
     */
    private long randomCountryId() {
        return Math.floorMod(UUID.randomUUID().getLeastSignificantBits(), 1_000_000_000_000L) + 1;
    }

    private void publish(long countryId) {
        new TransactionTemplate(txManager).executeWithoutResult(status ->
                eventBus.publish(new CountryStateChangedEvent(1L, countryId, "DRAFT", "ACTIVE", 1L))
        );
    }

    /** 查这个 countryId 对应的 outbox 行（可能 0 行、可能多行）。 */
    private List<EventOutbox> findRows(long countryId) {
        return outboxMapper.selectList(
                new LambdaQueryWrapper<EventOutbox>()
                        .eq(EventOutbox::getAggregateId, String.valueOf(countryId)));
    }

    /** 查这个 countryId 对应的**唯一**一行（查不到就当场失败）。 */
    private EventOutbox findRow(long countryId) {
        List<EventOutbox> rows = findRows(countryId);
        assertThat(rows)
                .as("本用例只 publish 一次 ⇒ 必须恰好一行 (countryId=%d)", countryId)
                .hasSize(1);
        return rows.get(0);
    }

    /**
     * 把 next_retry_at 拨到 1 天前 —— 让这一行**一定到期**、且**一定排在候选批次第一位**。
     *
     * <p><b>为什么是 1 天前而不是「现在减 1 秒」</b>:
     * <ul>
     *   <li><b>到期</b>: {@code next_retry_at} 是 {@code DATETIME}（秒精度）,
     *       而 publish 写进去的是 {@code occurredAt}（JVM 时钟, 带纳秒）⇒ MySQL
     *       <b>四舍五入</b> ⇒ 小数部分 ≥ 0.5 时这一行会被存成「下一秒」,
     *       publish 之后最长 0.5 秒内<b>不是到期行</b>。</li>
     *   <li><b>排第一</b>: 候选查询是 {@code ORDER BY next_retry_at, id LIMIT 50},
     *       而 {@code t_event_outbox} 是<b>所有 IT 共享</b>的表 ⇒ 别的 IT 留下的
     *       <b>更早</b>的到期行会排在我们的行前面 ⇒ 共享表里一旦累计 ≥50 条到期
     *       PENDING 行, 我们的行<b>永远进不了这一批</b>。拨到 1 天前 ⇒
     *       {@code next_retry_at} 最小 ⇒ 永远排第一 ⇒ 一轮就够。</li>
     * </ul>
     *
     * <p><b>⚠ 本 UPDATE 也会顺带刷新 {@code updated_at}</b>（{@code ON UPDATE CURRENT_TIMESTAMP}
     * ⇒ 行只要真的变了就会刷）⇒ <b>别在判龄相关的用例里用它</b>：
     * 判龄（回收陈旧 {@code PROCESSING} 行）读的就是 {@code updated_at}
     * ⇒ 一拨就把「这行看起来有多旧」改掉了。本文件里 case6（判龄）不拨、
     * case8（认领刷新 {@code updated_at}）不走这个 helper ⇒ 不受影响。
     */
    private void pullBack(Long rowId) {
        jdbcTemplate.update(
                "UPDATE t_event_outbox SET next_retry_at = DATE_SUB(NOW(), INTERVAL 1 DAY) WHERE id = ?",
                rowId);
    }

    /**
     * 反复 dispatch 直到这一行变成 DONE。
     *
     * <p><b>每轮先 {@link #pullBack(Long)}</b>（与 {@link #dispatchUntilAttempted(Long, int)} 对齐）:
     * 这一行一旦被别的 dispatcher 记账成 PENDING + 退避, {@code next_retry_at} 就被推到未来
     * ⇒ 不拨回去就再也捞不到它。拨到 1 天前还顺带保证它<b>一定到期</b>且<b>排在候选第一位</b>。
     *
     * <p>行一旦 DONE 就不会被再次认领 ⇒ 循环不会造成重复投递。
     */
    private void dispatchUntilDone(Long rowId) {
        for (int i = 0; i < 10; i++) {
            pullBack(rowId);
            dispatcher.dispatch();
            EventOutbox now = outboxMapper.selectById(rowId);
            if (OutboxStatus.DONE.name().equals(now.getStatus())) {
                return;
            }
        }
        throw new AssertionError("outbox row " + rowId + " 在 10 轮 dispatch 后仍未变成 DONE");
    }

    /**
     * 反复 dispatch 直到这一行的 {@code retry_count} 达到期望值。
     *
     * <p>用于「消费失败」的场景: 每次失败 {@code retry_count+1}、退回 PENDING 并退避。
     * 退避会把 {@code next_retry_at} 推到 30s 之后 ⇒ 必须先 {@link #pullBack(Long)}
     * 把它拨回过去, 否则下一轮根本捞不到这一行。
     */
    private void dispatchUntilAttempted(Long rowId, int expectedRetryCount) {
        for (int i = 0; i < 10; i++) {
            pullBack(rowId);
            dispatcher.dispatch();
            EventOutbox now = outboxMapper.selectById(rowId);
            if (now.getRetryCount() != null && now.getRetryCount() >= expectedRetryCount) {
                return;
            }
        }
        throw new AssertionError("outbox row " + rowId + " 在 10 轮 dispatch 后 retry_count 仍未达到 "
                + expectedRetryCount);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("等待被中断", e);
        }
    }
}
