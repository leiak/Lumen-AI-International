package com.lumen.cs.service;

/**
 * 工单 SLA 超时扫描（4.66）：由 {@code TicketSlaEscalationScheduler} 定时触发。
 * 与 4.2 派送异常 SLA（{@link EscalationService}）平行，作用对象是 4.61 的 CRM 工单。
 */
public interface TicketSlaService {

    /**
     * 扫描所有配置租户中超时的非终结工单：置位 breach 标记（条件更新幂等）→
     * 写 {@code SLA_BREACH} 日志 → 首次超时且未升级时自动升级
     * （reason=「SLA 超时自动升级」，经 {@code crm.ticket.escalated} 触发 4.65 通知）。
     *
     * @return 处理的工单数
     */
    int scan();
}
