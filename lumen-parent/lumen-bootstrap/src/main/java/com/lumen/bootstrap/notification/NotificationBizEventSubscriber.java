package com.lumen.bootstrap.notification;

import com.lumen.booking.event.BookingEvent;
import com.lumen.common.tenant.TenantContext;
import com.lumen.notification.config.NotificationProperties;
import com.lumen.notification.entity.RecipientUserRow;
import com.lumen.notification.mapper.NotificationRecipientMapper;
import com.lumen.notification.service.NotificationMessageService;
import com.lumen.notification.service.NotificationRecipient;
import com.lumen.order.event.OrderStateChangedEvent;
import com.lumen.quotation.event.QuotationEvent;
import com.lumen.tracking.event.TrackingEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 通知域业务事件订阅器（4.57）—— bootstrap 适配层。
 *
 * <p>订阅 5 类 outbox 事件（{@code order.state.changed} / {@code tracking.milestone_reached} /
 * {@code tracking.exception_escalated} / {@code quotation.issued} / {@code booking.confirmed}），
 * 解析客户绑定用户为接收方并调用 {@link NotificationMessageService#trigger} 创建消息。
 *
 * <p><b>失败隔离</b>：通知是旁路，本订阅器 <b>catch 全部异常只记 error 不反抛</b> ——
 * 否则 outbox 行会被重投直至 DEAD_LETTER（业务事件消费被通知故障拖死）。
 * 配合 {@code NotificationMessageServiceImpl.trigger} 的 {@code REQUIRES_NEW}，
 * 内层失败不会污染 dispatcher 的外层事务。
 *
 * <p><b>TenantContext</b>：listener 跑在 outboxExecutor 线程，ThreadLocal 不继承；
 * 从事件取 tenantId 设置，结束后恢复原值。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class NotificationBizEventSubscriber {

    public static final String TPL_ORDER_STATUS = "ORDER_STATUS";
    public static final String TPL_TRACKING_MILESTONE = "TRACKING_MILESTONE";
    public static final String TPL_EXCEPTION_ESCALATED = "EXCEPTION_ESCALATED";
    public static final String TPL_QUOTATION_ISSUED = "QUOTATION_ISSUED";
    public static final String TPL_BOOKING_CONFIRMED = "BOOKING_CONFIRMED";

    private static final Set<String> ORDER_NOTIFY_STATES =
            Set.of("CONFIRMED", "IN_OPERATION", "DELIVERED", "CANCELLED", "VOID");

    private final NotificationMessageService messageService;
    private final NotificationRecipientMapper recipientMapper;
    private final NotificationProperties properties;

    @EventListener
    public void onOrderStateChanged(OrderStateChangedEvent e) {
        guard(e.getTenantId(), e.getEventId(), "order.state.changed", () -> {
            String toState = e.getToState();
            if (toState == null || !ORDER_NOTIFY_STATES.contains(toState)) {
                return;
            }
            List<NotificationRecipient> recipients = customerRecipients(e.getTenantId(), e.getCustomerId(), false);
            if (recipients.isEmpty()) {
                log.info("通知跳过（订单无绑定客户用户）: orderId={} toState={}", e.getOrderId(), toState);
                return;
            }
            Map<String, Object> vars = new LinkedHashMap<>();
            vars.put("orderNo", str(e.getOrderNo()));
            vars.put("fromState", str(e.getFromState()));
            vars.put("toState", str(toState));
            vars.put("action", str(e.getAction()));
            messageService.trigger(e.getTenantId(), TPL_ORDER_STATUS, "order.state.changed", "ORDER",
                    e.getOrderId(), recipients, vars, e.getEventId());
        });
    }

    @EventListener
    public void onTrackingEvent(TrackingEvent e) {
        if (e instanceof TrackingEvent.MilestoneReached) {
            onMilestoneReached(e);
        } else if (e instanceof TrackingEvent.ExceptionEscalated) {
            onExceptionEscalated(e);
        }
    }

    private void onMilestoneReached(TrackingEvent e) {
        guard(e.getTenantId(), e.getEventId(), TrackingEvent.MILESTONE_REACHED, () -> {
            Long orderId = e.getOrderId();
            String orderNo = resolveOrderNo(e.getTenantId(), orderId);
            Long customerId = resolveOrderCustomerId(e.getTenantId(), orderId);
            List<NotificationRecipient> recipients = customerRecipients(e.getTenantId(), customerId, false);
            if (recipients.isEmpty()) {
                log.info("通知跳过（里程碑事件无绑定客户用户）: orderId={} mileCode={}", orderId, e.getMileCode());
                return;
            }
            Map<String, Object> vars = new LinkedHashMap<>();
            vars.put("orderNo", orderNo);
            vars.put("mileCode", str(e.getMileCode()));
            messageService.trigger(e.getTenantId(), TPL_TRACKING_MILESTONE, TrackingEvent.MILESTONE_REACHED,
                    "TRACKING", orderId, recipients, vars, e.getEventId());
        });
    }

    private void onExceptionEscalated(TrackingEvent e) {
        guard(e.getTenantId(), e.getEventId(), TrackingEvent.EXCEPTION_ESCALATED, () -> {
            Long orderId = e.getOrderId();
            String orderNo = resolveOrderNo(e.getTenantId(), orderId);
            Long customerId = resolveOrderCustomerId(e.getTenantId(), orderId);
            List<NotificationRecipient> recipients = new ArrayList<>(
                    customerRecipients(e.getTenantId(), customerId, true));
            recipients.addAll(internalRecipients());
            if (recipients.isEmpty()) {
                log.info("通知跳过（异常升级无可送达接收方）: orderId={}", orderId);
                return;
            }
            Map<String, Object> vars = new LinkedHashMap<>();
            vars.put("orderNo", orderNo);
            vars.put("reason", str(e.getReason()));
            messageService.trigger(e.getTenantId(), TPL_EXCEPTION_ESCALATED, TrackingEvent.EXCEPTION_ESCALATED,
                    "TRACKING", orderId, recipients, vars, e.getEventId());
        });
    }

    @EventListener
    public void onQuotationEvent(QuotationEvent e) {
        if (!(e instanceof QuotationEvent.Issued)) {
            return;
        }
        guard(e.getTenantId(), e.getEventId(), QuotationEvent.ISSUED, () -> {
            List<NotificationRecipient> recipients = customerRecipients(e.getTenantId(), e.getCustomerId(), false);
            if (recipients.isEmpty()) {
                log.info("通知跳过（报价事件无绑定客户用户）: quotationId={}", e.getQuotationId());
                return;
            }
            Map<String, Object> vars = new LinkedHashMap<>();
            vars.put("quotationId", e.getQuotationId() == null ? "" : String.valueOf(e.getQuotationId()));
            vars.put("inquiryId", e.getInquiryId() == null ? "" : String.valueOf(e.getInquiryId()));
            messageService.trigger(e.getTenantId(), TPL_QUOTATION_ISSUED, QuotationEvent.ISSUED,
                    "QUOTATION", e.getQuotationId(), recipients, vars, e.getEventId());
        });
    }

    @EventListener
    public void onBookingEvent(BookingEvent e) {
        if (!(e instanceof BookingEvent.Confirmed)) {
            return;
        }
        guard(e.getTenantId(), e.getEventId(), BookingEvent.CONFIRMED, () -> {
            Long orderId = e.getOrderId();
            String orderNo = resolveOrderNo(e.getTenantId(), orderId);
            Long customerId = resolveOrderCustomerId(e.getTenantId(), orderId);
            List<NotificationRecipient> recipients = customerRecipients(e.getTenantId(), customerId, false);
            if (recipients.isEmpty()) {
                log.info("通知跳过（订舱事件无绑定客户用户）: bookingId={}", e.getBookingId());
                return;
            }
            Map<String, Object> vars = new LinkedHashMap<>();
            vars.put("bookingId", e.getBookingId() == null ? "" : String.valueOf(e.getBookingId()));
            vars.put("orderNo", orderNo);
            messageService.trigger(e.getTenantId(), TPL_BOOKING_CONFIRMED, BookingEvent.CONFIRMED,
                    "BOOKING", e.getBookingId(), recipients, vars, e.getEventId());
        });
    }

    // --- helpers ---

    /** 设置租户上下文并执行；全部异常 catch 记 error，绝不反抛给 outbox。 */
    private void guard(Long tenantId, String eventId, String eventKey, Runnable action) {
        if (tenantId == null) {
            log.error("通知事件缺少 tenantId，跳过: eventType={} eventId={}", eventKey, eventId);
            return;
        }
        Long prev = TenantContext.get();
        try {
            TenantContext.set(tenantId);
            action.run();
        } catch (Exception ex) {
            log.error("通知事件订阅失败（已吞掉，不影响 outbox）: eventType={} eventId={} tenant={}",
                    eventKey, eventId, tenantId, ex);
        } finally {
            if (prev == null) {
                TenantContext.clear();
            } else {
                TenantContext.set(prev);
            }
        }
    }

    /** 客户绑定用户 → IN_APP / EMAIL（紧急事件再加 SMS）；无用户或 customerId 为空返回空列表。 */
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

    /** 内部邮箱（仅紧急事件 EMAIL）。 */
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

    private Long resolveOrderCustomerId(Long tenantId, Long orderId) {
        if (orderId == null) {
            return null;
        }
        return recipientMapper.selectOrderCustomerId(tenantId, orderId);
    }

    private String resolveOrderNo(Long tenantId, Long orderId) {
        if (orderId == null) {
            return "#";
        }
        String no = recipientMapper.selectOrderNo(tenantId, orderId);
        return no == null ? "#" + orderId : no;
    }

    private static String str(String v) {
        return v == null ? "" : v;
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }
}
