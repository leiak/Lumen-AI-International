package com.lumen.cs.listener;

import com.lumen.common.tenant.TenantContext;
import com.lumen.cs.CsConstants;
import com.lumen.cs.service.SlaEventService;
import com.lumen.dispatch.DispatchConstants;
import com.lumen.dispatch.event.DeliveryExceptionStateChangedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 异常工单状态机迁移事件监听器 (Iteration 4.2 PR6 finalize).
 *
 * <p>订阅 {@link DeliveryExceptionStateChangedEvent} (lumen-dispatch 在 4.1.x PR2
 * 已落地的 outbox 事件), 把工单状态机的状态迁移映射成 {@code t_sla_event} 行, 供
 * CS 客服台 SLA 视角审计 + 升级计时:
 *
 * <ul>
 *   <li>{@code OPEN} → {@code L1_RESPONSE_DUE} (timer start / restart on reopen)</li>
 *   <li>{@code INVESTIGATING} → {@code L1_RESPONDED} (L1 已响应, 计时起点切换)</li>
 *   <li>{@code RESOLVED} → {@code RESOLVED}</li>
 *   <li>{@code CANCELLED} → {@code CANCELLED}</li>
 *   <li>{@code CLOSED} → 不写 sla_event (审计由 dispatch 自身处理)</li>
 * </ul>
 *
 * <p><b>{@code OPEN} 事件来源 note (4.2 PR6 finalize):</b> {@code OPEN}
 * {@link DeliveryExceptionStateChangedEvent} <em>并非</em>仅在工单 create 时触发的
 * "首次 timer start" — {@link com.lumen.dispatch.service.DeliveryExceptionServiceImpl#create()}
 * 不发 outbox (与 {@link DeliveryExceptionStateChangedEvent} 类 Javadoc 一致),
 * 实际 {@code OPEN} 只可能从 {@code CLOSED → OPEN} 重开工单路径发出 (即
 * {@link com.lumen.dispatch.service.DeliveryExceptionServiceImpl#reopen()}). 因此
 * 本 listener 收到 {@code OPEN} 事件时, 语义应为「timer 重启」而非「timer 首次启动」;
 * CS 端 SLA 计时不会因 create 缺少事件而误判 (起点由 {@code wms_delivery_exception.created_at}
 * 兜底).
 *
 * <p><b>执行位置 (4.9):</b> 由 {@code OutboxDispatcher} 在 {@code outboxExecutor}
 * 线程 + 独立事务里调用 —— listener <b>不再标 {@code @Async}</b>。4.9 之前 listener
 * 自己带 {@code @Async}, 异常回不到 dispatcher, outbox 行照样标 DONE。
 *
 * <p><b>TenantContext 处理:</b> listener 在 {@code outboxExecutor} 线程上
 * 执行, ThreadLocal 不会继承. 必须从事件 {@link DeliveryExceptionStateChangedEvent#getTenantId()}
 * 取值并 set 到 TenantContext, 否则 {@code MybatisPlusConfig} 的
 * {@code TenantLineInnerInterceptor} 会以 tid=0 过滤, 看不到非 tenant=0 行.
 *
 * <p><b>幂等:</b> {@link SlaEventService#record} 依赖 {@code UNIQUE KEY
 * (exception_id, event_type, current_level, deleted)} 防并发重复, 同一工单同一
 * 状态点不会被并发写入多行 — listener 本身无状态, 写入也幂等: 事件被重复投递
 * (4.9 起唯一的重复来源是 dispatcher 的 at-least-once 重投 —— 进程崩在「认领成功」
 *  与「记账完成」之间时, 回收器会把行退回 PENDING 重投; 运维手工把 DEAD_LETTER
 *  行改回 PENDING 也算人工重放) 也只留一行.
 *
 * <p><b>失败处理 (4.9):</b> listener <b>会把异常抛回</b> dispatcher —— dispatcher
 * 记一次失败 ({@code retry_count+1}、写 {@code last_error}) 并按退避表重投;
 * 达到 {@code max_retries} 转 {@code DEAD_LETTER}。4.9 之前这里是 catch + log
 * 吞掉 —— 那时 listener 是 {@code @Async}, <b>没有 outbox 兜底重试链路</b>,
 * SLA 事件写失败只留一行日志, 没人会发现。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class DeliveryExceptionStateChangedEventListener {

    private final SlaEventService slaEventService;

    @EventListener
    public void onStateChanged(DeliveryExceptionStateChangedEvent e) throws Exception {
        try {
            TenantContext.set(e.getTenantId());
            String slaEventType = mapToSlaEventType(e.getToState());
            if (slaEventType == null) {
                // CLOSED 等非 SLA 事件 → 不写 sla_event, 仅记日志
                log.debug("Skip SLA event for exception {} state {} (tenant={}, no SLA mapping)",
                    e.getExceptionId(), e.getToState(), e.getTenantId());
                return;
            }
            // 默认 level=L1; listener 不做 level 推断 (那是 EscalationService 的职责).
            // 4.53 实测订正: t_sla_event.severity 为 NOT NULL, 原先传 null 使每次
            // delivery_exception.state_changed 事件派发都抛 DataIntegrityViolation 进死信;
            // 现按既有 type → severity 口径派生 (与 EscalationServiceImpl 一致).
            slaEventService.record(
                e.getTenantId(),
                e.getExceptionId(),
                slaEventType,
                CsConstants.LEVEL_L1,
                com.lumen.cs.service.impl.ExceptionSlaAggregationService.deriveSeverity(e.getType()),
                e.getOccurredAt(),
                null
            );
            log.info("Exception {} state {} -> sla_event {} (tenant={})",
                e.getExceptionId(), e.getToState(), slaEventType, e.getTenantId());
        } catch (Exception ex) {
            // 4.9: 失败要抛回 dispatcher —— 它会记一次失败并退避重投。
            log.error("Failed to record SLA event for exception {} state {} (tenant={})",
                e.getExceptionId(), e.getToState(), e.getTenantId(), ex);
            throw ex;
        } finally {
            TenantContext.clear();
        }
    }

    /**
     * 工单状态 → SLA event type 映射.
     *
     * @return {@code null} 表示不需要写 sla_event (e.g. CLOSED — dispatch 自身审计已覆盖)
     */
    private static String mapToSlaEventType(String toState) {
        if (toState == null) return null;
        return switch (toState) {
            case DispatchConstants.EX_OPEN          -> CsConstants.SLA_EVENT_L1_RESPONSE_DUE;
            case DispatchConstants.EX_INVESTIGATING -> CsConstants.SLA_EVENT_L1_RESPONDED;
            case DispatchConstants.EX_RESOLVED      -> CsConstants.SLA_EVENT_RESOLVED;
            case DispatchConstants.EX_CANCELLED     -> CsConstants.SLA_EVENT_CANCELLED;
            case DispatchConstants.EX_CLOSED        -> null; // 不写 sla_event
            default -> {
                log.warn("Unknown exception state {} — skip SLA event", toState);
                yield null;
            }
        };
    }
}
