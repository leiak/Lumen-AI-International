package com.lumen.cs.listener;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.common.tenant.TenantContext;
import com.lumen.cs.dto.CrmTicketDtos;
import com.lumen.cs.entity.CrmTicket;
import com.lumen.cs.entity.WmsDeliveryExceptionView;
import com.lumen.cs.mapper.CrmTicketMapper;
import com.lumen.cs.mapper.OrderViewMapper;
import com.lumen.cs.mapper.WmsDeliveryExceptionViewMapper;
import com.lumen.cs.service.CrmTicketService;
import com.lumen.dispatch.event.ExceptionEscalatedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 派送异常升级 → 自动建 CS 工单（4.66）。
 *
 * <p>订阅 {@link ExceptionEscalatedEvent}（{@code exception.escalated}，dispatch 模块 outbox）：
 * 按 {@code exception_id} 幂等（已有工单跳过，防 at-least-once 重投重复建单），无则自动建单
 * ——type=COMPLAINT、source=OTHER、priority 由 severity 映射（HIGH→HIGH / MEDIUM→NORMAL /
 * LOW→LOW，未知→NORMAL）、orderId 取自 {@code wms_delivery_exception} 只读视图、
 * customerId 由 t_order 只读查询解析（查不到留 null 降级）。
 * 建单走 {@code CrmTicketService.create}（自动落 SLA deadline 并发 {@code crm.ticket.created}
 * 事件 → 4.65 通知客户）。
 *
 * <p><b>失败隔离</b>：联动是旁路增强，guard catch 全部异常只记 error 不反抛——
 * 建单失败不应让异常升级事件重投进死信（事件本体已被 dispatch 消费）。
 * TenantContext 由本监听器设置/恢复（listener 跑在 outboxExecutor 线程）。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class DeliveryExceptionTicketLinkListener {

    private final CrmTicketService ticketService;
    private final CrmTicketMapper ticketMapper;
    private final WmsDeliveryExceptionViewMapper exceptionViewMapper;
    private final OrderViewMapper orderViewMapper;

    @EventListener
    public void onExceptionEscalated(ExceptionEscalatedEvent e) {
        if (e.getTenantId() == null || e.getExceptionId() == null) {
            log.error("异常升级事件缺少 tenantId/exceptionId，跳过建单: eventId={}", e.getEventId());
            return;
        }
        Long prev = TenantContext.get();
        try {
            TenantContext.set(e.getTenantId());
            createLinkedTicket(e);
        } catch (Exception ex) {
            log.error("派送异常联动建单失败（已吞掉，不影响 outbox）: exceptionId={} eventId={}",
                    e.getExceptionId(), e.getEventId(), ex);
        } finally {
            if (prev == null) {
                TenantContext.clear();
            } else {
                TenantContext.set(prev);
            }
        }
    }

    private void createLinkedTicket(ExceptionEscalatedEvent e) {
        Long existing = ticketMapper.selectCount(new LambdaQueryWrapper<CrmTicket>()
                .eq(CrmTicket::getTenantId, e.getTenantId())
                .eq(CrmTicket::getExceptionId, e.getExceptionId()));
        if (existing != null && existing > 0) {
            log.info("异常 {} 已存在联动工单，跳过重复建单", e.getExceptionId());
            return;
        }

        WmsDeliveryExceptionView exception = exceptionViewMapper.selectById(e.getExceptionId());
        Long orderId = exception == null ? null : exception.getOrderId();
        Long customerId = orderId == null ? null
                : orderViewMapper.selectCustomerId(e.getTenantId(), orderId);

        String description = "派送异常升级自动建单：severity=" + str(e.getSeverity())
                + "，" + str(e.getFromLevel()) + "→" + str(e.getToLevel())
                + "，累计 " + (e.getBusinessMinutesElapsed() == null ? "-" : e.getBusinessMinutesElapsed())
                + " 分钟";
        CrmTicketDtos.CreateRequest req = new CrmTicketDtos.CreateRequest(
                "派送异常升级跟进 " + e.getExceptionId(),
                description,
                "COMPLAINT",
                "OTHER",
                mapPriority(e.getSeverity()),
                customerId,
                orderId,
                e.getExceptionId());
        CrmTicketDtos.View created = ticketService.create(e.getTenantId(), null, req);
        log.info("异常 {} 升级联动建单完成: ticketId={} ticketNo={}",
                e.getExceptionId(),
                created == null ? null : created.id(),
                created == null ? null : created.ticketNo());
    }

    private static String mapPriority(String severity) {
        if (severity == null) {
            return "NORMAL";
        }
        return switch (severity) {
            case "HIGH" -> "HIGH";
            case "LOW" -> "LOW";
            default -> "NORMAL";
        };
    }

    private static String str(String v) {
        return v == null ? "-" : v;
    }
}
