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

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证 Outbox 模式端到端：
 * 1. {@link EventBus#publish} 写入一行 PENDING 的 outbox 行（与调用方在同一事务）
 * 2. {@link OutboxDispatcher#dispatch} 读取该行，反序列化并通过 Spring
 *    ApplicationEventPublisher 重新发布，{@link OutboxTestListener} 收到事件
 * 3. dispatcher 把该行标记为 DONE
 *
 * <p>4.9 起后台轮询被 {@code lumen.outbox.enabled=false} 关掉 ⇒ 本测试的投递
 * 100% 来自手工 {@code dispatch()}，没有第二个投递源。
 * <p><b>口径（4.9 门禁 2 修复后统一）</b>: 全仓所有 IT 上下文默认都关掉了后台 poller
 * （{@code IntegrationBase} 统一设 {@code lumen.outbox.enabled=false}）
 * ⇒ 本 IT 运行期间没有后台投递源; 只有 {@code CsEscalationIT} /
 * {@code OrderBillingAccrualIT} 两个上下文开着后台 poller，
 * 而它们在各自类结束后就被 {@code @DirtiesContext(AFTER_CLASS)} 关掉
 * ⇒ 与本 IT 不重叠（failsafe 串行跑 IT 类）。
 *
 * 因为 {@code DefaultEventBus.publish} 是 {@code @Transactional(propagation = MANDATORY)}，
 * 这里用 {@link TransactionTemplate} 包一层显式事务，事务提交后 selectList 才能看到该行。
 *
 * 监听器独立成顶层 {@link OutboxTestListener}（见该类注释），避免 static nested
 * {@code @Component} 在 @SpringBootTest 上下文里事件未被 @EventListener 投递的边角问题。
 */
@Import(OutboxTestListener.class)
@TestPropertySource(properties = "lumen.outbox.enabled=false")
class OutboxProducerConsumerIT extends IntegrationBase {

    @Autowired EventBus eventBus;
    @Autowired EventOutboxMapper outboxMapper;
    @Autowired OutboxDispatcher dispatcher;
    @Autowired OutboxTestListener listener;
    @Autowired PlatformTransactionManager txManager;

    @Test
    void publish_writesOutboxRow_andDispatcherDelivers() {
        listener.clear();
        // 多租户拦截器（MybatisPlusConfig.TenantLineInnerInterceptor）要求
        // 查询时 tenant_id 必须等于 TenantContext 的值；这里事件 tenantId=1L，
        // 所以查询前要把 TenantContext 设为 1L，避免被自动注入 `AND tenant_id = 0` 过滤掉。
        TenantContext.set(1L);
        try {
            // 【复用模式 fix】aggregateId 派生自 UUID long，保证每次测试不撞
            //     上一次跑留下的同 aggregateId 行（reuse mode 不清表）。
            //     aggregateId 列存的是 String.valueOf(countryId)，所以 select 用
            //     String.valueOf(countryId) 过滤。
            long countryId = Math.abs(UUID.randomUUID().getLeastSignificantBits());

            // 必须显式开事务：publish() 的传播是 MANDATORY
            TransactionTemplate tx = new TransactionTemplate(txManager);
            tx.executeWithoutResult(status ->
                    eventBus.publish(new CountryStateChangedEvent(1L, countryId, "DRAFT", "ACTIVE", 1L))
            );

            // 1) outbox 立即有 1 行 PENDING（事务已提交，可见）
            List<EventOutbox> rows = outboxMapper.selectList(
                    new LambdaQueryWrapper<EventOutbox>().eq(EventOutbox::getAggregateId, String.valueOf(countryId))
            );
            assertThat(rows).hasSize(1);
            assertThat(rows.get(0).getStatus()).isEqualTo(OutboxStatus.PENDING.name());

            // 4.9: EventBus.publish 不再直发 ⇒ publish 路径上没有任何投递,
            // 不需要 (也没有意义) 再 clear 一次。

            // 2) 手动触发一次 dispatcher。
            //    4.9 起后台 @Scheduled poller 已关掉（基类 IntegrationBase 全局统一设的）
            //    ⇒ 没有第二个投递源。
            //    仍保留重试循环：t_event_outbox 是所有 IT 共享的表, 候选查询是
            //    ORDER BY next_retry_at, id LIMIT 50, 别的 IT 留下的到期行可能把我们的行挤出
            //    这一批。窗口从 5×50ms 放宽到 10×200ms（规格 §五 要求）。
            EventOutbox row = null;
            for (int i = 0; i < 10; i++) {
                dispatcher.dispatch();
                row = outboxMapper.selectById(rows.get(0).getId());
                if (row.getStatus().equals(OutboxStatus.DONE.name())) {
                    break;
                }
                try { Thread.sleep(200); } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }

            // 3) 行变 DONE
            assertThat(row).isNotNull();
            assertThat(row.getStatus()).isEqualTo(OutboxStatus.DONE.name());

            // 4) 我们的 countryId 恰好被投递 1 次 (只数自己的 —— outbox 表是所有 IT 共享的,
            //    手工 dispatch 会把别的 IT 留下的 PENDING 行也捞出来消费)。
            List<com.lumen.extension.outbox.events.CountryStateChangedEvent> mine =
                    listener.getReceived().stream()
                            .filter(e -> e.getCountryId().equals(countryId))
                            .toList();
            assertThat(mine)
                    .as("dispatcher 必须把这个 countryId 恰好投递一次")
                    .hasSize(1);
            assertThat(mine.get(0).getNewState()).isEqualTo("ACTIVE");
            assertThat(mine.get(0).getOldState()).isEqualTo("DRAFT");
        } finally {
            TenantContext.clear();
        }
    }

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }
}