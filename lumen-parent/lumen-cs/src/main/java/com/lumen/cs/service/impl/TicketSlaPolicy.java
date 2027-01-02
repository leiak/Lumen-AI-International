package com.lumen.cs.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.cs.entity.CrmTicket;
import com.lumen.cs.entity.TicketSlaConfig;
import com.lumen.cs.mapper.TicketSlaConfigMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 工单 SLA 时限计算（4.66，create 钩子）：按租户+优先级查配置，
 * 回填 {@code sla_response_deadline} / {@code sla_resolve_deadline}。
 * 无配置 → 保持 null（不计时，向后兼容；配置管理接口后置遗留）。
 */
@Component
@RequiredArgsConstructor
public class TicketSlaPolicy {

    private final TicketSlaConfigMapper configMapper;

    public void apply(Long tenantId, CrmTicket ticket) {
        if (tenantId == null || ticket == null || ticket.getPriority() == null) {
            return;
        }
        TicketSlaConfig config = configMapper.selectOne(new LambdaQueryWrapper<TicketSlaConfig>()
                .eq(TicketSlaConfig::getTenantId, tenantId)
                .eq(TicketSlaConfig::getPriority, ticket.getPriority()));
        if (config == null || config.getResponseMinutes() == null || config.getResolveMinutes() == null) {
            return;
        }
        // 统一 DB 时钟：deadline 与扫描判定同源，避免 JVM/DB 时区错位
        LocalDateTime now = configMapper.selectDbNow();
        ticket.setSlaResponseDeadline(now.plusMinutes(config.getResponseMinutes()));
        ticket.setSlaResolveDeadline(now.plusMinutes(config.getResolveMinutes()));
    }
}
