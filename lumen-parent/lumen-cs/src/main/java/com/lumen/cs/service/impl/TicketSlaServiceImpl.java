package com.lumen.cs.service.impl;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.common.tenant.TenantContext;
import com.lumen.cs.dto.CrmTicketDtos;
import com.lumen.cs.entity.CrmTicket;
import com.lumen.cs.entity.CrmTicketLog;
import com.lumen.cs.mapper.CrmTicketLogMapper;
import com.lumen.cs.mapper.CrmTicketMapper;
import com.lumen.cs.service.CrmTicketService;
import com.lumen.cs.service.TicketSlaService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 工单 SLA 超时扫描实现（4.66）。
 *
 * <p>语义（详见 specs/2027-01-02-iteration-4.66-ticket-sla-design.md §3.2）：
 * <ul>
 *   <li>响应超时：deadline 已过且未分派（{@code assigned_at IS NULL}）；</li>
 *   <li>解决超时：deadline 已过且未解决（非终结状态由扫描范围保证）；</li>
 *   <li>置位走 {@code eq(flag, false)} 条件更新——并发/重扫幂等；</li>
 *   <li>首次 breach（任意一类）且 {@code escalated=false} → 自动升级一次
 *       （状态集 NEW/ASSIGNED/IN_PROGRESS 与 {@code escalate} 的 CANCELABLE 一致）；</li>
 *   <li>单租户异常吞掉只记 error，不影响其它租户与下一个 tick。</li>
 * </ul>
 */
@Service
@Slf4j
public class TicketSlaServiceImpl implements TicketSlaService {

    private static final String ACTION_SLA_BREACH = "SLA_BREACH";
    private static final String AUTO_ESCALATE_REASON = "SLA 超时自动升级";

    private final CrmTicketMapper ticketMapper;
    private final CrmTicketLogMapper logMapper;
    private final CrmTicketService ticketService;
    private final com.lumen.cs.mapper.TicketSlaConfigMapper slaConfigMapper;
    private final List<Long> scanTenants;

    public TicketSlaServiceImpl(CrmTicketMapper ticketMapper,
                                CrmTicketLogMapper logMapper,
                                CrmTicketService ticketService,
                                com.lumen.cs.mapper.TicketSlaConfigMapper slaConfigMapper,
                                @Value("${lumen.cs.scan-tenants:1}") String scanTenantsCsv) {
        this.ticketMapper = ticketMapper;
        this.logMapper = logMapper;
        this.ticketService = ticketService;
        this.slaConfigMapper = slaConfigMapper;
        this.scanTenants = parseCsv(scanTenantsCsv);
    }

    @Override
    public int scan() {
        int processed = 0;
        for (Long tenantId : scanTenants) {
            try {
                processed += scanTenant(tenantId);
            } catch (Exception e) {
                log.error("工单 SLA 扫描失败（已吞掉）: tenant={}", tenantId, e);
            }
        }
        return processed;
    }

    private int scanTenant(Long tenantId) {
        // 统一 DB 时钟：与 deadline 写入同源，避免 JVM/DB 时区错位
        LocalDateTime now = slaConfigMapper.selectDbNow();
        Long prev = TenantContext.get();
        try {
            // 候选查询也要在租户上下文内执行（TenantLineInnerInterceptor 以 tid 过滤）
            TenantContext.set(tenantId);
            LambdaQueryWrapper<CrmTicket> q = new LambdaQueryWrapper<CrmTicket>()
                    .eq(CrmTicket::getTenantId, tenantId)
                    .in(CrmTicket::getStatus, CrmTicketServiceImpl.NEW, CrmTicketServiceImpl.ASSIGNED,
                            CrmTicketServiceImpl.IN_PROGRESS)
                    .and(w -> w
                            .and(r -> r.eq(CrmTicket::getSlaResponseBreached, false)
                                    .isNotNull(CrmTicket::getSlaResponseDeadline)
                                    .lt(CrmTicket::getSlaResponseDeadline, now)
                                    .isNull(CrmTicket::getAssignedAt))
                            .or(s -> s.eq(CrmTicket::getSlaResolveBreached, false)
                                    .isNotNull(CrmTicket::getSlaResolveDeadline)
                                    .lt(CrmTicket::getSlaResolveDeadline, now)));
            List<CrmTicket> candidates = ticketMapper.selectList(q);
            int count = 0;
            for (CrmTicket ticket : candidates) {
                try {
                    if (processTicket(tenantId, ticket, now)) {
                        count++;
                    }
                } catch (Exception e) {
                    log.error("工单 SLA 处理失败（已吞掉）: tenant={} ticketId={}",
                            tenantId, ticket.getId(), e);
                }
            }
            return count;
        } finally {
            if (prev == null) {
                TenantContext.clear();
            } else {
                TenantContext.set(prev);
            }
        }
    }

    private boolean processTicket(Long tenantId, CrmTicket ticket, LocalDateTime now) {
        boolean responseBreach = !Boolean.TRUE.equals(ticket.getSlaResponseBreached())
                && ticket.getSlaResponseDeadline() != null
                && now.isAfter(ticket.getSlaResponseDeadline())
                && ticket.getAssignedAt() == null;
        boolean resolveBreach = !Boolean.TRUE.equals(ticket.getSlaResolveBreached())
                && ticket.getSlaResolveDeadline() != null
                && now.isAfter(ticket.getSlaResolveDeadline());
        if (!responseBreach && !resolveBreach) {
            return false;
        }

        CrmTicket update = new CrmTicket();
        LambdaUpdateWrapper<CrmTicket> w = new LambdaUpdateWrapper<CrmTicket>()
                .eq(CrmTicket::getTenantId, tenantId)
                .eq(CrmTicket::getId, ticket.getId());
        if (responseBreach) {
            update.setSlaResponseBreached(true);
            w.eq(CrmTicket::getSlaResponseBreached, false);
        }
        if (resolveBreach) {
            update.setSlaResolveBreached(true);
            w.eq(CrmTicket::getSlaResolveBreached, false);
        }
        int affected = ticketMapper.update(update, w);
        if (affected == 0) {
            log.info("工单 SLA 置位竞态跳过: ticketId={}", ticket.getId());
            return false;
        }

        if (responseBreach) {
            writeBreachLog(ticket, "SLA 响应超时（未及时分派）");
        }
        if (resolveBreach) {
            writeBreachLog(ticket, "SLA 解决超时");
        }

        if (!Boolean.TRUE.equals(ticket.getEscalated())) {
            try {
                ticketService.escalate(tenantId, ticket.getId(), null,
                        new CrmTicketDtos.EscalateRequest(AUTO_ESCALATE_REASON));
            } catch (Exception e) {
                // 升级失败（状态已变更/已达上限）不影响 breach 记账
                log.warn("工单 SLA 自动升级失败: ticketId={} ticketNo={}",
                        ticket.getId(), ticket.getTicketNo(), e);
            }
        }
        return true;
    }

    private void writeBreachLog(CrmTicket ticket, String content) {
        CrmTicketLog entry = new CrmTicketLog();
        entry.setTenantId(ticket.getTenantId());
        entry.setTicketId(ticket.getId());
        entry.setAction(ACTION_SLA_BREACH);
        entry.setFromStatus(ticket.getStatus());
        entry.setToStatus(ticket.getStatus());
        entry.setOperatorId(null);
        entry.setOperatorName("SYSTEM");
        entry.setContent(content);
        logMapper.insert(entry);
    }

    private static List<Long> parseCsv(String csv) {
        if (csv == null || csv.isBlank()) {
            return List.of(1L);
        }
        return java.util.Arrays.stream(csv.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(Long::valueOf)
                .toList();
    }
}
