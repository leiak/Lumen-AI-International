package com.lumen.integration;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.outbox.EventOutbox;
import com.lumen.extension.outbox.EventOutboxMapper;
import com.lumen.extension.outbox.OutboxDispatcher;
import com.lumen.extension.outbox.events.CountryStateChangedEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证 Outbox + 异步消费 端到端：
 *
 * <ol>
 *   <li>{@link #publishInsideRolledBackTransaction_noOutboxRowAndNotDelivered} —
 *       {@link EventBus#publish} 在事务里插入一行 outbox，事务被回滚 →
 *       该行消失，dispatcher 路径上没有 row 可消费，{@link OutboxAsyncListener}
 *       不应该因 dispatcher 路径而收到任何事件。</li>
 *   <li>{@link #asyncListenerReceivesAfterCommit_viaOutboxDispatcher} —
 *       事务提交一行 outbox → {@link OutboxDispatcher#dispatch}
 *       （全仓所有 IT 上下文默认都关掉了后台 poller —— {@code IntegrationBase}
 *       统一设 {@code lumen.outbox.enabled=false} ⇒ 本 IT 运行期间没有后台投递源）
 *       拾取该行并通过 {@code ApplicationEventPublisher}
 *       重新发布事件，{@link OutboxAsyncListener}（自己 executor.execute 到
 *       outboxExecutor）异步收到事件。</li>
 * </ol>
 *
 * <p>注意点：
 * <ul>
 *   <li>4.9 起 {@link com.lumen.extension.outbox.DefaultEventBus#publish}
 *       <b>不再直发</b> ⇒ publish 路径上没有任何投递, 「sync-publish 副作用」
 *       不复存在; 后台 {@code @Scheduled} poller 也被
 *       {@code lumen.outbox.enabled=false} 关掉 ⇒ <b>投递源唯一</b>。</li>
 *   <li>{@code EventBus.publish} 是 {@code @Transactional(MANDATORY)}，必须用
 *       {@link TransactionTemplate} 包一层显式事务。</li>
 *   <li><b>投递源唯一的口径</b>（4.9 门禁 2 修复后统一）: 全仓所有 IT 上下文默认都关掉了
 *       后台 poller（{@code IntegrationBase} 统一设
 *       {@code lumen.outbox.enabled=false}）⇒ 本 IT 运行期间没有后台投递源;
 *       只有 {@code CsEscalationIT} / {@code OrderBillingAccrualIT} 两个上下文
 *       开着后台 poller，而它们在各自类结束后就被
 *       {@code @DirtiesContext(AFTER_CLASS)} 关掉 ⇒ 与本 IT 不重叠
 *       （failsafe 串行跑 IT 类）。
 *       ⇒ 加上手工 {@code dispatch()} 与「EventBus 不再直发」，
 *       本测试可以严格断言「恰好 1 条」。
 *       （{@link OutboxAsyncListener} 自己往线程池提交消费动作，所以 dispatcher
 *       返回时列表可能还没更新 —— 用例里用有界轮询等它。）</li>
 *   <li>{@link OutboxAsyncListener} 走顶层 {@code @Component} + {@code @Import}
 *       模式（与 {@link OutboxTestListener} 一致），避开 static nested
 *       {@code @Component} 在 @SpringBootTest 里 @EventListener 偶发漏注册的
 *       边角问题。</li>
 * </ul>
 *
 * <p>{@code TransactionTemplate} 不是 Spring 默认 bean，必须在测试里现造：
 * {@code new TransactionTemplate(txManager)}。
 *
 * <p>{@code @Async("outboxExecutor")} 需要 {@code @EnableAsync} 处于激活状态。
 * 这里通过 {@code @SpringBootTest} 加载 {@code LumenApplication}（已标注
 * {@code @EnableAsync}），同时 {@code AsyncConfig} 也自带
 * {@code @EnableAsync}，所以异步能力始终可用。
 */
@Import(OutboxAsyncListener.class)
@TestPropertySource(properties = "lumen.outbox.enabled=false")
class OutboxAsyncIT extends IntegrationBase {

    @Autowired EventBus eventBus;
    @Autowired EventOutboxMapper outboxMapper;
    @Autowired OutboxDispatcher dispatcher;
    @Autowired OutboxAsyncListener listener;
    @Autowired PlatformTransactionManager txManager;

    @Test
    void publishInsideRolledBackTransaction_noOutboxRowAndNotDelivered() throws Exception {
        listener.clear();
        // 多租户拦截器要求查询时 tenant_id 必须等于 TenantContext；这里事件 tenantId=1L。
        TenantContext.set(1L);
        try {
            // 必须显式开事务：publish() 的传播是 MANDATORY。
            //
            // 回滚语义(4.5D-1 收尾时订正 —— 见 README.dev.md §15.18):
            // 最外层 status.setRollbackOnly() 在 commit 时是**静默回滚、零异常** ——
            // Spring 6.1.6 AbstractPlatformTransactionManager.commit() 里
            // defStatus.isLocalRollbackOnly() 分支直接 processRollback(status, false) 然后
            // return —— **不经过 processCommit()**, 更不抛异常。
            // UnexpectedRollbackException **只在全局 rollback-only 时才抛**
            // (commit() 的 isGlobalRollbackOnly() 分支 → processRollback(status, true);
            //  内层参与型事务失败并被标 rollback-only 的典型场景) —— 最外层这个
            // setRollbackOnly() 不会抛它。
            //
            // 所以这里**不需要** try/catch。而且原来那个 catch (RuntimeException commitEx)
            // 是有害的: ① 它永不命中(上面那条); ② 它宽到能吞掉 eventBus.publish() 的
            // **真实失败** —— 「压根没写进去」也会让下面的 isEmpty() 空洞地通过。
            //
            // 改成: 事务回调内先断言 outbox 行**确实已经写入**(未提交, 但对本事务自己的
            // 连接可见), 回滚**之后**才断言查不到行 —— 少了事务内那一步,
            // 「压根没写进去」这条路径就会让断言空洞地绿。
            TransactionTemplate tx = new TransactionTemplate(txManager);
            tx.executeWithoutResult(status -> {
                eventBus.publish(new CountryStateChangedEvent(1L, 400L, "DRAFT", "ACTIVE", 1L));

                // 事务内: 证明这一行**确实写进去了**(未提交, 但对本事务自己的连接可见)。
                assertThat(outboxMapper.selectList(
                        new LambdaQueryWrapper<EventOutbox>().eq(EventOutbox::getAggregateId, "400")))
                    .as("事务内: outbox 行已经写入 (未提交) —— 证明下面断言的「回滚后为空」是真回滚")
                    .hasSize(1);

                status.setRollbackOnly();
            });

            // 1) 回滚后没有 outbox 行
            List<EventOutbox> rows = outboxMapper.selectList(
                    new LambdaQueryWrapper<EventOutbox>().eq(EventOutbox::getAggregateId, "400")
            );
            assertThat(rows)
                    .as("outbox row must not exist after rollback")
                    .isEmpty();

            // 2) 4.9: EventBus.publish 不再直发 ⇒ publish 路径上没有任何投递,
            //    不需要等 async 副作用再 clear。直接手工 dispatch ——
            //    dispatcher 路径上没有 row (事务回滚了), 不会投递。
            dispatcher.dispatch();
            Thread.sleep(300);

            // 3) dispatcher 路径上没有 row（事务回滚了）⇒ listener 不会收到任何事件。
            //    4.9 起 EventBus.publish 不再直发 ⇒ publish 路径上本来就没有投递，
            //    「sync-publish 副作用」这个概念已不复存在。
            //    只看 countryId=400 —— outbox 表是所有 IT 共享的, 别的 IT 留下的
            //    country.state_changed 行也会被 dispatcher 捞出来派发,
            //    那些行不在本断言范围内。
            assertThat(listener.getReceived().stream()
                    .filter(e -> e.getCountryId().equals(400L))
                    .toList())
                    .as("dispatcher path must not deliver any event for countryId=400 when the outbox row was rolled back")
                    .isEmpty();
        } finally {
            TenantContext.clear();
        }
    }

    @Test
    void asyncListenerReceivesAfterCommit_viaOutboxDispatcher() throws Exception {
        listener.clear();
        TenantContext.set(1L);
        try {
            // 1) 显式开事务提交一行 outbox
            TransactionTemplate tx = new TransactionTemplate(txManager);
            tx.executeWithoutResult(status ->
                    eventBus.publish(new CountryStateChangedEvent(1L, 401L, "DRAFT", "ACTIVE", 1L))
            );

            // 2) 4.9: 后台 @Scheduled poller 被 lumen.outbox.enabled=false 关掉
            //    （基类 IntegrationBase 全局统一设的 ⇒ 本 IT 运行期间没有后台投递源）
            //    ⇒ 行只会被下面的手工 dispatch 投递一次。

            // 3) 手动触发 dispatcher（后台 poller 已全局关着 ⇒ 手动 dispatch 是唯一投递源）；
            //    循环重试是因为
            //    t_event_outbox 是所有 IT 共享的表，别处留下的到期行可能挤占候选批次
            //    （4.9 的认领是条件 UPDATE，不再有 FOR UPDATE SKIP LOCKED 的行锁争用）。
            for (int i = 0; i < 10; i++) {
                dispatcher.dispatch();
                long mine = listener.getReceived().stream()
                        .filter(e -> e.getCountryId().equals(401L)).count();
                if (mine > 0) {
                    break;
                }
                Thread.sleep(200);
            }

            // 4) countryId=401 的事件**恰好**投递 1 次 —— 4.9 起投递源唯一
            //    （publish 不再直发 + 后台 poller 被基类统一关掉）
            //    ⇒ 只能由手工 dispatch 投递一次。
            // OutboxAsyncListener 自己把消费动作提交到线程池 ⇒ dispatcher 返回时
            // 列表可能还没更新 ⇒ 上面那个循环已经等到收到了才 break。
            List<com.lumen.extension.outbox.events.CountryStateChangedEvent> mine =
                    listener.getReceived().stream()
                            .filter(e -> e.getCountryId().equals(401L))
                            .toList();
            assertThat(mine)
                    .as("dispatcher 必须把 countryId=401 恰好投递一次")
                    .hasSize(1);
        } finally {
            TenantContext.clear();
        }
    }

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }
}