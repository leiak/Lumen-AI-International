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
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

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
 *       {@code last_error} 非空、退避生效；再失败一次 ⇒ {@code DEAD_LETTER}。</li>
 *   <li>{@code listenerSwallowsException_rowStillMarkedDone} —— <b>回归护栏</b>：
 *       内部 catch 吞异常的 listener ⇒ 行照样被标 {@code DONE}（记录现状）。</li>
 *   <li>{@code staleProcessingRowIsReclaimed} —— 卡在 {@code PROCESSING} 的行被回收任务退回 PENDING。</li>
 *   <li>{@code unknownEventType_isRecordedAsFailure} —— 毒丸消息直接记失败，<b>不进消费阶段</b>。</li>
 *   <li>{@code claim_refreshesUpdatedAt_withDbClock} —— 认领后 {@code updated_at} 被刷成 <b>DB 时钟</b>
 *       （全仓库唯一一处依赖 MySQL 的 {@code ON UPDATE CURRENT_TIMESTAMP}）。</li>
 * </ol>
 *
 * <p>后台 @Scheduled poller 被 {@code lumen.outbox.enabled=false} 关掉 ⇒
 * 投递源唯一, 每个用例的断言都是确定的。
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
 * ① 断言必须按 {@code countryId} 过滤; ② 候选查询是 {@code ORDER BY next_retry_at, id LIMIT 50},
 * 我们的行可能被别的 IT 留下的到期行挤出这一批 ⇒ 用例里用
 * {@link #dispatchUntilDone(Long)} / {@link #dispatchUntilAttempted(Long, int)}
 * 循环到「我们的行确实被处理过」为止。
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
        assertThat(after.getStatus()).isEqualTo(OutboxStatus.DONE.name());
        assertThat(after.getProcessedAt()).isNotNull();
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

        // 即使之后有 dispatch, 也没有行可投 ⇒ listener 依然一次都没被调用
        dispatcher.dispatch();
        sleep(300);

        assertThat(listener.getReceived())
                .as("孤儿提单的成因被堵死: 业务回滚 ⇒ 没有任何消费发生")
                .noneMatch(e -> e.getCountryId().equals(countryId));
    }

    // ================================================================
    // Case 4: 消费失败 ⇒ 重试 ⇒ 死信
    // ================================================================

    @Test
    @DisplayName("case4: 消费抛异常 ⇒ retry_count+1 + last_error + 退避 ⇒ 再失败进 DEAD_LETTER")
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
            assertThat(after.getRetryCount()).isEqualTo(1);
            assertThat(after.getLastError())
                    .as("失败原因要留下来给运维看")
                    .isNotBlank()
                    .contains("simulated listener failure");
            assertThat(after.getNextRetryAt())
                    .as("退避表第 1 级 = 30 秒")
                    .isAfter(LocalDateTime.now().plusSeconds(20));

            // ---- 第 2 次失败: max_retries=2 ⇒ DEAD_LETTER ----
            jdbcTemplate.update("UPDATE t_event_outbox SET max_retries = 2 WHERE id = ?", row.getId());
            dispatchUntilAttempted(row.getId(), 2);

            EventOutbox dead = outboxMapper.selectById(row.getId());
            assertThat(dead.getStatus()).isEqualTo(OutboxStatus.DEAD_LETTER.name());
            assertThat(dead.getRetryCount()).isEqualTo(2);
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
        assertThat(swallowingListener.getCallCount())
                .as("吞异常的 listener 确实被调用了")
                .isGreaterThanOrEqualTo(1);
        assertThat(after.getStatus())
                .as("⚠️ 现状: 异常被 listener 内部吞掉 ⇒ dispatcher 以为成功 ⇒ 行标 DONE。"
                        + "重试链路覆盖不到这一类 listener —— 这条用例就是用来提醒这件事的")
                .isEqualTo(OutboxStatus.DONE.name());
    }

    // ================================================================
    // Case 6: 卡在 PROCESSING 的行会被回收
    // ================================================================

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
        assertThat(after.getStatus()).isEqualTo(OutboxStatus.PENDING.name());
        assertThat(after.getRetryCount()).isEqualTo(1);
        assertThat(after.getLastError()).contains("Unknown event type");
        assertThat(listener.getReceived())
                .as("毒丸消息不该进消费阶段")
                .noneMatch(e -> e.getCountryId().equals(countryId));
    }

    // ================================================================
    // Case 8: 认领会把 updated_at 刷成 DB 时钟
    // ================================================================

    @Test
    @DisplayName("case8: 认领后 updated_at 被刷成 DB 时钟 (ON UPDATE CURRENT_TIMESTAMP)")
    void claim_refreshesUpdatedAt_withDbClock() {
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
        assertThat(outboxMapper.claimForProcessing(row.getId(), before.getVersion())).isEqualTo(1);

        EventOutbox after = outboxMapper.selectById(row.getId());
        assertThat(after.getUpdatedAt())
                .as("认领后 updated_at 必须被刷成当前时间 (DB 时钟) —— "
                        + "回收判龄完全建立在这条行为上 (全仓库唯一一处依赖 ON UPDATE 的地方)")
                .isAfter(LocalDateTime.now().minusMinutes(1));
    }

    // ================================================================
    // helpers
    // ================================================================

    private long randomCountryId() {
        return Math.abs(UUID.randomUUID().getLeastSignificantBits());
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
        assertThat(rows).hasSize(1);
        return rows.get(0);
    }

    /** 把 next_retry_at 拨回过去, 让下一次 dispatch 能重新捞到这一行。 */
    private void pullBack(Long rowId) {
        jdbcTemplate.update(
                "UPDATE t_event_outbox SET next_retry_at = ? WHERE id = ?",
                java.sql.Timestamp.valueOf(LocalDateTime.now().minusSeconds(1)), rowId);
    }

    /**
     * 反复 dispatch 直到这一行变成 DONE。
     *
     * <p><b>为什么不能只 dispatch 一次</b>: {@code t_event_outbox} 是**所有 IT 共享**的表,
     * 手工 {@code dispatch()} 会把表里所有到期的 PENDING 行都捞出来消费, 而候选查询是
     * {@code ORDER BY next_retry_at, id LIMIT 50} ⇒ 别的 IT 留下的到期行可能把我们的行挤出这一批。
     * 所以要循环到「我们的行确实被处理过」为止。
     *
     * <p>行一旦 DONE 就不会被再次认领 ⇒ 循环不会造成重复投递。
     */
    private void dispatchUntilDone(Long rowId) {
        for (int i = 0; i < 10; i++) {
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
