package com.lumen.dispatch.listener;

import com.lumen.common.tenant.TenantContext;
import com.lumen.dispatch.entity.WmsDeliveryException;
import com.lumen.dispatch.event.ExceptionEscalatedEvent;
import com.lumen.dispatch.mapper.WmsDeliveryExceptionMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 异常工单 SLA 升级事件监听器 (Iteration 4.2 PR5).
 *
 * <p>订阅 {@link ExceptionEscalatedEvent} (lumen-cs EscalationService 发出的 outbox 事件),
 * 把 {@code wms_delivery_exception.handler} 字段更新为 {@code newHandlerUsername}
 * (L2/L3 升级后的目标处理人).
 *
 * <p><b>执行位置 (4.9):</b> 由 {@code OutboxDispatcher} 在 {@code outboxExecutor}
 * 线程 + 独立事务里调用 —— listener <b>不再标 {@code @Async}</b>。4.9 之前
 * listener 自己带 {@code @Async}, 异常回不到 dispatcher, outbox 行照样标 DONE。
 *
 * <p><b>TenantContext 处理:</b> dispatcher 的消费线程上 {@link TenantContext}
 * ThreadLocal 是空的。必须从事件 {@link ExceptionEscalatedEvent#getTenantId()}
 * 取值并 set 到 TenantContext, 否则 {@code MybatisPlusConfig} 的
 * {@code TenantLineInnerInterceptor} 会以 tid=0 过滤, 看不到非 tenant=0 行。
 * 见 {@link com.lumen.dispatch.event.WmsOutboundShippedListener} 同款模式。
 *
 * <p><b>幂等 (4.9 修正):</b> 同一事件被重复投递时, handler 字段多次写入<b>相同值</b> ——
 * L2/L3 的 handler 由 {@code SlaLevelResolver#pickUserForLevel} 选出: 租户内第一个
 * 持有对应 cs_* 角色的用户; 该租户没有真人时兜底 {@code system_{tenantId}_{level}}。
 * <b>不会</b>因为「乐观锁冲突」而抛异常:
 * MyBatis-Plus 的乐观锁拦截器 ({@code OptimisticLockerInnerInterceptor}) 在
 * 「UPDATE 影响 0 行」时<b>不抛任何异常</b>（MP 3.5.7 里压根没有
 * {@code OptimisticLockException} 这个类; 它只可能抛 {@code MybatisPlusException}
 * 或用户自己 {@code setException} 注入的异常）, 只是这次写没生效(被并发写覆盖)而已。
 *
 * <p><b>失败处理 (4.9):</b> listener <b>会把异常抛回</b> dispatcher —— dispatcher
 * 记一次失败并按退避表重投; 达到 {@code max_retries} 转 {@code DEAD_LETTER}。
 * 4.9 之前这里是 catch + log 吞掉 (因为 listener 是 {@code @Async}, 没有 outbox
 * 兜底重试链路)。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ExceptionEscalatedEventListener {

    private final WmsDeliveryExceptionMapper mapper;

    @EventListener
    public void onEscalated(ExceptionEscalatedEvent e) throws Exception {
        try {
            TenantContext.set(e.getTenantId());
            WmsDeliveryException ex = mapper.selectById(e.getExceptionId());
            if (ex == null) {
                log.warn("Escalation event for unknown exception {} (tenant={}), ignored",
                    e.getExceptionId(), e.getTenantId());
                return;
            }
            ex.setHandler(e.getNewHandlerUsername());
            mapper.updateById(ex);
            log.info("Exception {} escalated {} -> {}, handler set to {} (tenant={}, elapsed={}min)",
                e.getExceptionId(), e.getFromLevel(), e.getToLevel(),
                e.getNewHandlerUsername(), e.getTenantId(), e.getBusinessMinutesElapsed());
        } catch (Exception ex) {
            // 4.9: 失败要抛回 dispatcher —— 它会记一次失败并退避重投。
            log.error("Failed to update handler for escalated exception {} (tenant={})",
                e.getExceptionId(), e.getTenantId(), ex);
            throw ex;
        } finally {
            TenantContext.clear();
        }
    }
}
