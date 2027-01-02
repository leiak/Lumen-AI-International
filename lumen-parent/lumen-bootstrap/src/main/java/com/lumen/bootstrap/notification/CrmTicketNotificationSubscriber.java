package com.lumen.bootstrap.notification;

import com.lumen.common.tenant.TenantContext;
import com.lumen.cs.event.CrmTicketEvent;
import com.lumen.notification.config.NotificationProperties;
import com.lumen.notification.entity.RecipientUserRow;
import com.lumen.notification.mapper.NotificationRecipientMapper;
import com.lumen.notification.service.NotificationMessageService;
import com.lumen.notification.service.NotificationRecipient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 4.65 — crm.ticket.* 事件通知订阅器（bootstrap 适配层）。
 *
 * <p>矩阵（详见 specs/2027-01-02-iteration-4.65-ticket-notification-design.md）：
 * <ul>
 *   <li>created → 客户绑定用户 IN_APP+EMAIL（TICKET_CREATED，vars: ticketNo/title）</li>
 *   <li>assigned → 指派人 IN_APP（TICKET_ASSIGNED）</li>
 *   <li>started/resolved/closed/cancelled → 客户 IN_APP+EMAIL（TICKET_STATUS）</li>
 *   <li>escalated → 客户 IN_APP+EMAIL+SMS + 内部邮箱 EMAIL（TICKET_ESCALATED）</li>
 *   <li>rated → 不通知（满意度为内部质量数据）</li>
 * </ul>
 *
 * <p>失败隔离与 TenantContext 语义同 {@link NotificationBizEventSubscriber}：
 * catch 全部异常只记 error 不反抛；listener 跑在 outbox 线程，租户上下文自行设置/恢复。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class CrmTicketNotificationSubscriber {

    public static final String TPL_TICKET_CREATED = "TICKET_CREATED";
    public static final String TPL_TICKET_ASSIGNED = "TICKET_ASSIGNED";
    public static final String TPL_TICKET_STATUS = "TICKET_STATUS";
    public static final String TPL_TICKET_ESCALATED = "TICKET_ESCALATED";

    private static final String BIZ_TYPE = "CRM_TICKET";

    private final NotificationMessageService messageService;
    private final NotificationRecipientMapper recipientMapper;
    private final NotificationProperties properties;

    @EventListener
    public void onCrmTicketEvent(CrmTicketEvent e) {
        if (e instanceof CrmTicketEvent.Created) {
            onCreated(e);
        } else if (e instanceof CrmTicketEvent.Assigned) {
            onAssigned(e);
        } else if (e instanceof CrmTicketEvent.Escalated) {
            onEscalated(e);
        } else if (e instanceof CrmTicketEvent.Rated) {
            // 设计决策：满意度为内部质量数据，不产生客户/内部通知
        } else {
            onStatusChanged(e);
        }
    }

    private void onCreated(CrmTicketEvent e) {
        guard(e, TPL_TICKET_CREATED, () -> {
            List<NotificationRecipient> recipients =
                    customerRecipients(e.getTenantId(), resolveCustomerId(e), false);
            if (recipients.isEmpty()) {
                log.info("通知跳过（工单创建无绑定客户用户）: ticketId={} ticketNo={}",
                        e.getTicketId(), e.getTicketNo());
                return;
            }
            Map<String, Object> vars = new LinkedHashMap<>();
            vars.put("ticketNo", str(e.getTicketNo()));
            vars.put("title", str(recipientMapper.selectTicketTitle(e.getTenantId(), e.getTicketId())));
            messageService.trigger(e.getTenantId(), TPL_TICKET_CREATED, CrmTicketEvent.CREATED,
                    BIZ_TYPE, e.getTicketId(), recipients, vars, e.getEventId());
        });
    }

    private void onAssigned(CrmTicketEvent e) {
        guard(e, TPL_TICKET_ASSIGNED, () -> {
            Long assigneeId = e.getAssigneeId();
            RecipientUserRow user = assigneeId == null ? null
                    : recipientMapper.selectUser(e.getTenantId(), assigneeId);
            if (user == null || user.getUserId() == null) {
                log.info("通知跳过（工单指派无有效指派人）: ticketId={} assigneeId={}",
                        e.getTicketId(), assigneeId);
                return;
            }
            List<NotificationRecipient> recipients = List.of(
                    new NotificationRecipient("IN_APP", assigneeId, null, "user:" + assigneeId));
            Map<String, Object> vars = new LinkedHashMap<>();
            vars.put("ticketNo", str(e.getTicketNo()));
            messageService.trigger(e.getTenantId(), TPL_TICKET_ASSIGNED, CrmTicketEvent.ASSIGNED,
                    BIZ_TYPE, e.getTicketId(), recipients, vars, e.getEventId());
        });
    }

    private void onStatusChanged(CrmTicketEvent e) {
        guard(e, TPL_TICKET_STATUS, () -> {
            List<NotificationRecipient> recipients =
                    customerRecipients(e.getTenantId(), resolveCustomerId(e), false);
            if (recipients.isEmpty()) {
                log.info("通知跳过（工单状态事件无绑定客户用户）: ticketId={} toStatus={}",
                        e.getTicketId(), e.getToStatus());
                return;
            }
            Map<String, Object> vars = new LinkedHashMap<>();
            vars.put("ticketNo", str(e.getTicketNo()));
            vars.put("fromStatus", str(e.getFromStatus()));
            vars.put("toStatus", str(e.getToStatus()));
            messageService.trigger(e.getTenantId(), TPL_TICKET_STATUS, e.eventType(),
                    BIZ_TYPE, e.getTicketId(), recipients, vars, e.getEventId());
        });
    }

    private void onEscalated(CrmTicketEvent e) {
        guard(e, TPL_TICKET_ESCALATED, () -> {
            List<NotificationRecipient> recipients = new ArrayList<>(
                    customerRecipients(e.getTenantId(), resolveCustomerId(e), true));
            recipients.addAll(internalRecipients());
            if (recipients.isEmpty()) {
                log.info("通知跳过（工单升级无可送达接收方）: ticketId={}", e.getTicketId());
                return;
            }
            Map<String, Object> vars = new LinkedHashMap<>();
            vars.put("ticketNo", str(e.getTicketNo()));
            vars.put("reason", str(e.getReason()));
            messageService.trigger(e.getTenantId(), TPL_TICKET_ESCALATED, CrmTicketEvent.ESCALATED,
                    BIZ_TYPE, e.getTicketId(), recipients, vars, e.getEventId());
        });
    }

    // --- helpers（与 NotificationBizEventSubscriber 同语义） ---

    private void guard(CrmTicketEvent e, String tpl, Runnable action) {
        if (e.getTenantId() == null) {
            log.error("通知事件缺少 tenantId，跳过: template={} eventId={}", tpl, e.getEventId());
            return;
        }
        Long prev = TenantContext.get();
        try {
            TenantContext.set(e.getTenantId());
            action.run();
        } catch (Exception ex) {
            log.error("工单通知订阅失败（已吞掉，不影响 outbox）: template={} eventId={} ticketId={}",
                    tpl, e.getEventId(), e.getTicketId(), ex);
        } finally {
            if (prev == null) {
                TenantContext.clear();
            } else {
                TenantContext.set(prev);
            }
        }
    }

    private Long resolveCustomerId(CrmTicketEvent e) {
        if (e.getTicketId() == null) {
            return null;
        }
        return recipientMapper.selectTicketCustomerId(e.getTenantId(), e.getTicketId());
    }

    private List<NotificationRecipient> customerRecipients(Long tenantId, Long customerId, boolean includeSms) {
        if (customerId == null) {
            return List.of();
        }
        List<RecipientUserRow> users = recipientMapper.selectCustomerUsers(tenantId, customerId);
        if (users == null || users.isEmpty()) {
            return List.of();
        }
        List<NotificationRecipient> out = new ArrayList<>();
        for (RecipientUserRow u : users) {
            if (u == null || u.getUserId() == null) {
                continue;
            }
            out.add(new NotificationRecipient("IN_APP", u.getUserId(), customerId, "user:" + u.getUserId()));
            if (hasText(u.getEmail())) {
                out.add(new NotificationRecipient("EMAIL", u.getUserId(), customerId, u.getEmail().trim()));
            }
            if (includeSms && hasText(u.getPhone())) {
                out.add(new NotificationRecipient("SMS", u.getUserId(), customerId, u.getPhone().trim()));
            }
        }
        return out;
    }

    private List<NotificationRecipient> internalRecipients() {
        List<String> emails = properties.getInternalEmails();
        if (emails == null || emails.isEmpty()) {
            return List.of();
        }
        List<NotificationRecipient> out = new ArrayList<>();
        for (String raw : emails) {
            if (raw == null) {
                continue;
            }
            for (String part : raw.split(",")) {
                String email = part.trim();
                if (!email.isEmpty()) {
                    out.add(new NotificationRecipient("EMAIL", null, null, email));
                }
            }
        }
        return out;
    }

    private static String str(String v) {
        return v == null ? "" : v;
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }
}
