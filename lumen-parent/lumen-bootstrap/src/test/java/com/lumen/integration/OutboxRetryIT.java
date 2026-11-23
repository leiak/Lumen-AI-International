package com.lumen.integration;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.outbox.EventOutbox;
import com.lumen.extension.outbox.EventOutboxMapper;
import com.lumen.extension.outbox.OutboxDispatcher;
import com.lumen.extension.outbox.OutboxStatus;
import com.lumen.extension.outbox.events.CountryStateChangedEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证 Outbox 重试 → 死信 链路：
 * <ol>
 *   <li>监听器每次都抛异常，{@link OutboxDispatcher#dispatch} 把行从 PENDING
 *       改成 PENDING（retryCount++，nextRetryAt 推后）。</li>
 *   <li>连续 3 次失败后（maxRetries=3 的语义是 TOTAL attempts = 3），
 *       状态翻转为 {@link OutboxStatus#DEAD_LETTER}。</li>
 * </ol>
 *
 * <p>监听器独立成顶层 {@link OutboxRetryFailingListener}（见该类注释），
 * 避免 static nested {@code @Component} 在 @SpringBootTest 上下文里事件未被
 * @EventListener 投递的边角问题（同 Task 7 在 commit fdd65d0 的修复）。
 */
@Import(OutboxRetryFailingListener.class)
@TestPropertySource(properties = "lumen.outbox.enabled=false")
class OutboxRetryIT extends IntegrationBase {

    @Autowired EventBus eventBus;
    @Autowired EventOutboxMapper outboxMapper;
    @Autowired OutboxDispatcher dispatcher;
    @Autowired OutboxRetryFailingListener failingListener;
    @Autowired PlatformTransactionManager txManager;

    @Test
    void listenerAlwaysFails_rowGoesDeadLetterAfterThreeAttempts() {
        // 多租户拦截器要求查询时 tenant_id 等于 TenantContext，这里事件 tenantId=1L
        TenantContext.set(1L);
        try {
            // 1) 默认让监听器"不抛"。4.9 起 EventBus.publish 不再直发 ⇒ publish
            //    路径上**没有任何投递**, 事务不会被 listener 异常打断。
            //    （4.9 之前必须先 setShouldFail(false)，否则 publish 末尾的同步
            //    publishEvent 会抛异常，把刚 insert 的 outbox 行一起 rollback 掉。）
            failingListener.setShouldFail(false);
            failingListener.setCallCount(0);

            // 【复用模式 fix】countryId 派生自 UUID long，避免撞上一次跑留下的
            //     aggregateId=200 行（reuse mode 不清表）。
            long countryId = Math.abs(UUID.randomUUID().getLeastSignificantBits());

            // 2) 显式开事务：publish() 传播是 MANDATORY
            TransactionTemplate tx = new TransactionTemplate(txManager);
            tx.executeWithoutResult(status ->
                    eventBus.publish(new CountryStateChangedEvent(1L, countryId, "DRAFT", "ACTIVE", 1L))
            );

            // 2.5) 立刻把 nextRetryAt 推到 +1h，**锁住**这一行。
            //     全仓 IT 默认关掉后台 poller（基类 IntegrationBase 统一设
            //     lumen.outbox.enabled=false）⇒ 这一行只可能被本 IT 的手工 dispatch 碰到
            //     ⇒ 重试次数完全由本测试驱动。
            //     （step 5 的 dispatch 循环每次会显式拉回 nextRetryAt 再 dispatch。）
            List<EventOutbox> justInsertedRows = outboxMapper.selectList(
                    new LambdaQueryWrapper<EventOutbox>().eq(EventOutbox::getAggregateId, String.valueOf(countryId))
            );
            assertThat(justInsertedRows).hasSize(1);
            EventOutbox justInserted = justInsertedRows.get(0);
            justInserted.setNextRetryAt(LocalDateTime.now().plusHours(1));
            outboxMapper.updateById(justInserted);

            // 3) 进入重试阶段：重置调用计数，再打开失败模式。
            //    4.9 起 EventBus.publish 不再直发 ⇒ publish 路径上**没有任何投递**
            //    ⇒ 没有「publish 路径留下的副作用」要清；这里重置的是调用计数本身
            //    （保留这一行是为了让用例不依赖前面发生过几次消费）。
            failingListener.setCallCount(0);
            failingListener.setShouldFail(true);

            Long rowId = justInserted.getId();

            // 5) 循环派发：每次失败后把 nextRetryAt 拉回到过去，让下次 selectPendingBatch
            //    能立即拿到（默认 30s/120s/600s 后才重试，测试里等不起）。
            //    最多循环 4 次：1 → retryCount=1 (still PENDING)；
            //                    2 → retryCount=2 (still PENDING)；
            //                    3 → retryCount=3 == maxRetries → DEAD_LETTER；
            //                    第 4 次循环时检测到 DEAD_LETTER 直接 break。
            for (int i = 0; i < 4; i++) {
                EventOutbox row = outboxMapper.selectById(rowId);
                if (OutboxStatus.DEAD_LETTER.name().equals(row.getStatus())) {
                    break;
                }
                row.setNextRetryAt(LocalDateTime.now().minusSeconds(1));
                outboxMapper.updateById(row);

                dispatcher.dispatch();
            }

            // 6) 最终断言
            EventOutbox finalRow = outboxMapper.selectById(rowId);
            assertThat(finalRow.getStatus()).isEqualTo(OutboxStatus.DEAD_LETTER.name());
            assertThat(finalRow.getRetryCount()).isEqualTo(3);
            assertThat(failingListener.getCallCount()).isGreaterThanOrEqualTo(3);
        } finally {
            // 关掉失败模式，避免污染后续共享 @SpringBootTest 上下文的 IT
            // （其它 IT 也会被这个 @Component 投递事件）
            failingListener.setShouldFail(false);
            TenantContext.clear();
        }
    }

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    /**
     * Poison message：直接 insert 一行 event_type 是 dispatcher 不认识的 type，
     * {@code OutboxDispatcher.parseEvent} 抛 {@code IllegalArgumentException} →
     * catch 路径 → retryCount++ → 到达 maxRetries → DEAD_LETTER。
     *
     * <p>用 unknown event_type 而不是损坏 JSON：t_event_outbox.payload 是 MySQL
     * JSON 列，INSERT 阶段就会被服务端校验拒掉；unknown type 同样能触发
     * 重试+死信链路，并且不依赖 Jackson 反序列化错误的具体形态。
     *
     * <p>maxRetries=2 加速：attempt 1 retryCount=1 PENDING，
     * attempt 2 retryCount=2 == maxRetries → DEAD_LETTER。
     */
    @Test
    void poisonMessage_unknownEventType_goesDeadLetterAfterMaxRetries() {
        TenantContext.set(1L);
        try {
            failingListener.setShouldFail(false);

            // 直接 insert 一行 dispatcher 不认识的 type
            EventOutbox row = new EventOutbox();
            row.setEventId(UUID.randomUUID().toString());
            row.setEventType("totally.unknown.event_type");  // dispatcher's switch throws
            row.setAggregateType("SysCountry");
            row.setAggregateId(String.valueOf(Math.abs(UUID.randomUUID().getLeastSignificantBits())));  // 复用模式不撞
            row.setTenantId(1L);
            row.setPayload("{\"placeholder\":1}");  // 语法合法 JSON 即可
            row.setStatus(OutboxStatus.PENDING.name());
            row.setNextRetryAt(LocalDateTime.now().minusSeconds(1));
            row.setRetryCount(0);
            row.setMaxRetries(2);
            TransactionTemplate tx = new TransactionTemplate(txManager);
            tx.executeWithoutResult(s -> outboxMapper.insert(row));

            // 立刻把 nextRetryAt 推到 +1h，锁住这一行。
            // 全仓 IT 默认关掉后台 poller（基类 IntegrationBase 统一设置）
            // ⇒ 这里的重试只由本测试的 dispatch 驱动，
            // retryCount 计数稳定（4.9 之前会被 poller 抢跑改掉）。
            EventOutbox inserted = outboxMapper.selectById(row.getId());
            inserted.setNextRetryAt(LocalDateTime.now().plusHours(1));
            outboxMapper.updateById(inserted);

            // 调度 2 次：每次都抛 IllegalArgumentException，最终 DEAD_LETTER
            for (int i = 0; i < 2; i++) {
                EventOutbox fresh = outboxMapper.selectById(row.getId());
                if (OutboxStatus.DEAD_LETTER.name().equals(fresh.getStatus())) break;
                fresh.setNextRetryAt(LocalDateTime.now().minusSeconds(1));
                outboxMapper.updateById(fresh);

                dispatcher.dispatch();
            }

            EventOutbox finalRow = outboxMapper.selectById(row.getId());
            assertThat(finalRow.getStatus()).isEqualTo(OutboxStatus.DEAD_LETTER.name());
            assertThat(finalRow.getRetryCount()).isEqualTo(2);
            // lastError 应包含 "Unknown event type"
            assertThat(finalRow.getLastError()).isNotBlank();
            assertThat(finalRow.getLastError()).contains("Unknown event type");
        } finally {
            failingListener.setShouldFail(false);
            TenantContext.clear();
        }
    }
}