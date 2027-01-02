package com.lumen.bootstrap.notification;

import com.lumen.cs.event.CrmTicketEvent;
import com.lumen.notification.config.NotificationProperties;
import com.lumen.notification.entity.RecipientUserRow;
import com.lumen.notification.mapper.NotificationRecipientMapper;
import com.lumen.notification.service.NotificationMessageService;
import com.lumen.notification.service.NotificationRecipient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 4.65 — crm.ticket.* 事件订阅器单测：模板/接收方/vars/dedup 矩阵与失败隔离。 */
@DisplayName("CRM Ticket Notification Subscriber (4.65)")
class CrmTicketNotificationSubscriberTest {

    private static final long TENANT = 1L;
    private static final long TICKET_ID = 9001L;
    private static final long CUSTOMER_ID = 42L;
    private static final long ASSIGNEE_ID = 11L;
    private static final long OPERATOR_ID = 1L;
    private static final String TICKET_NO = "TK20270102-0001";
    private static final String EVENT_ID = "evt-465-0001";

    private NotificationMessageService messageService;
    private NotificationRecipientMapper recipientMapper;
    private NotificationProperties properties;
    private CrmTicketNotificationSubscriber subscriber;

    @BeforeEach
    void setUp() {
        messageService = mock(NotificationMessageService.class);
        recipientMapper = mock(NotificationRecipientMapper.class);
        properties = new NotificationProperties();
        subscriber = new CrmTicketNotificationSubscriber(messageService, recipientMapper, properties);
    }

    private RecipientUserRow user(Long id, String email, String phone) {
        RecipientUserRow row = new RecipientUserRow();
        row.setUserId(id);
        row.setEmail(email);
        row.setPhone(phone);
        row.setRealName("用户" + id);
        return row;
    }

    private void stubTicket(long customerId, String title) {
        when(recipientMapper.selectTicketCustomerId(TENANT, TICKET_ID)).thenReturn(customerId);
        when(recipientMapper.selectTicketTitle(TENANT, TICKET_ID)).thenReturn(title);
        when(recipientMapper.selectCustomerUsers(TENANT, customerId))
                .thenReturn(List.of(user(8001L, "c1@example.com", "13800000001"),
                        user(8002L, null, "13800000002")));
    }

    private CrmTicketEvent ev(String type, String from, String to, Long assignee, String reason) {
        return CrmTicketEvent.of(type, TENANT, TICKET_ID, TICKET_NO, from, to,
                "HIGH", assignee, OPERATOR_ID, reason);
    }

    private static NotificationRecipient rec(String channel, Long userId, Long customerId, String addr) {
        return new NotificationRecipient(channel, userId, customerId, addr);
    }

    @Test
    @DisplayName("created → 客户绑定用户 IN_APP+EMAIL，模板 TICKET_CREATED，vars 含 title")
    void created_notifiesCustomerUsers() {
        stubTicket(CUSTOMER_ID, "货物破损投诉");
        CrmTicketEvent e = ev(CrmTicketEvent.CREATED, null, "NEW", null, null);

        subscriber.onCrmTicketEvent(e);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NotificationRecipient>> cap = ArgumentCaptor.forClass(List.class);
        verify(messageService).trigger(eq(TENANT), eq("TICKET_CREATED"),
                eq(CrmTicketEvent.CREATED), eq("CRM_TICKET"), eq(TICKET_ID),
                cap.capture(), any(), eq(e.getEventId()));
        // eventId 与 DomainEvent 内部生成一致即可：dedupBase 断言放在其他用例用真实 eventId
        List<NotificationRecipient> recipients = cap.getValue();
        assertThat(recipients).containsExactlyInAnyOrder(
                rec("IN_APP", 8001L, CUSTOMER_ID, "user:8001"),
                rec("EMAIL", 8001L, CUSTOMER_ID, "c1@example.com"),
                rec("IN_APP", 8002L, CUSTOMER_ID, "user:8002"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> vars = ArgumentCaptor.forClass(Map.class);
        verify(messageService).trigger(eq(TENANT), eq("TICKET_CREATED"),
                eq(CrmTicketEvent.CREATED), eq("CRM_TICKET"), eq(TICKET_ID),
                any(), vars.capture(), any());
        assertThat(vars.getValue()).containsEntry("ticketNo", TICKET_NO)
                .containsEntry("title", "货物破损投诉");
    }

    @Test
    @DisplayName("assigned → 仅指派人 IN_APP，模板 TICKET_ASSIGNED")
    void assigned_notifiesAssigneeOnly() {
        when(recipientMapper.selectUser(TENANT, ASSIGNEE_ID)).thenReturn(user(ASSIGNEE_ID, "a@example.com", null));
        CrmTicketEvent e = ev(CrmTicketEvent.ASSIGNED, "NEW", "ASSIGNED", ASSIGNEE_ID, null);

        subscriber.onCrmTicketEvent(e);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NotificationRecipient>> cap = ArgumentCaptor.forClass(List.class);
        verify(messageService).trigger(eq(TENANT), eq("TICKET_ASSIGNED"),
                eq(CrmTicketEvent.ASSIGNED), eq("CRM_TICKET"), eq(TICKET_ID),
                cap.capture(), any(), any());
        assertThat(cap.getValue()).containsExactly(
                rec("IN_APP", ASSIGNEE_ID, null, "user:" + ASSIGNEE_ID));
    }

    @Test
    @DisplayName("started/resolved/closed/cancelled → 客户 IN_APP+EMAIL，模板 TICKET_STATUS")
    void statusEvents_useStatusTemplate() {
        stubTicket(CUSTOMER_ID, "标题");
        for (String type : List.of(CrmTicketEvent.STARTED, CrmTicketEvent.RESOLVED,
                CrmTicketEvent.CLOSED, CrmTicketEvent.CANCELLED)) {
            subscriber.onCrmTicketEvent(ev(type, "ASSIGNED", type.substring(type.lastIndexOf('.') + 1)
                    .toUpperCase(), ASSIGNEE_ID, null));
        }
        verify(messageService, org.mockito.Mockito.times(4)).trigger(eq(TENANT),
                eq("TICKET_STATUS"), anyString(), eq("CRM_TICKET"), eq(TICKET_ID),
                any(), any(), any());
    }

    @Test
    @DisplayName("escalated → 客户 IN_APP+EMAIL+SMS + 内部邮箱 EMAIL，模板 TICKET_ESCALATED")
    void escalated_addsSmsAndInternalEmails() {
        stubTicket(CUSTOMER_ID, "标题");
        properties.setInternalEmails(List.of("ops@lumen.com", " cs@lumen.com "));
        CrmTicketEvent e = ev(CrmTicketEvent.ESCALATED, "ASSIGNED", "ESCALATED", ASSIGNEE_ID, "客户催办");

        subscriber.onCrmTicketEvent(e);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NotificationRecipient>> cap = ArgumentCaptor.forClass(List.class);
        verify(messageService).trigger(eq(TENANT), eq("TICKET_ESCALATED"),
                eq(CrmTicketEvent.ESCALATED), eq("CRM_TICKET"), eq(TICKET_ID),
                cap.capture(), any(), any());
        assertThat(cap.getValue()).containsExactlyInAnyOrder(
                rec("IN_APP", 8001L, CUSTOMER_ID, "user:8001"),
                rec("EMAIL", 8001L, CUSTOMER_ID, "c1@example.com"),
                rec("SMS", 8001L, CUSTOMER_ID, "13800000001"),
                rec("IN_APP", 8002L, CUSTOMER_ID, "user:8002"),
                rec("SMS", 8002L, CUSTOMER_ID, "13800000002"),
                rec("EMAIL", null, null, "ops@lumen.com"),
                rec("EMAIL", null, null, "cs@lumen.com"));
    }

    @Test
    @DisplayName("rated → 不触发任何通知")
    void rated_skipsNotification() {
        subscriber.onCrmTicketEvent(ev(CrmTicketEvent.RATED, "RESOLVED", "CLOSED", ASSIGNEE_ID, null));
        verify(messageService, never()).trigger(anyLong(), anyString(), anyString(),
                anyString(), anyLong(), any(), any(), anyString());
    }

    @Test
    @DisplayName("客户无绑定用户 → 跳过不触发；指派人为空 → 跳过")
    void emptyRecipients_skip() {
        when(recipientMapper.selectTicketCustomerId(TENANT, TICKET_ID)).thenReturn(CUSTOMER_ID);
        when(recipientMapper.selectCustomerUsers(TENANT, CUSTOMER_ID)).thenReturn(List.of());
        subscriber.onCrmTicketEvent(ev(CrmTicketEvent.CREATED, null, "NEW", null, null));
        verify(messageService, never()).trigger(anyLong(), anyString(), anyString(),
                anyString(), anyLong(), any(), any(), anyString());

        when(recipientMapper.selectUser(TENANT, ASSIGNEE_ID)).thenReturn(null);
        subscriber.onCrmTicketEvent(ev(CrmTicketEvent.ASSIGNED, "NEW", "ASSIGNED", ASSIGNEE_ID, null));
        verify(messageService, never()).trigger(anyLong(), anyString(), anyString(),
                anyString(), anyLong(), any(), any(), anyString());
    }

    @Test
    @DisplayName("内部异常被吞掉不反抛（通知是旁路，不拖死 outbox）")
    void exceptions_swallowed() {
        when(recipientMapper.selectTicketCustomerId(TENANT, TICKET_ID))
                .thenThrow(new RuntimeException("db down"));
        assertThatCode(() -> subscriber.onCrmTicketEvent(
                ev(CrmTicketEvent.CREATED, null, "NEW", null, null))).doesNotThrowAnyException();
        verify(messageService, never()).trigger(anyLong(), anyString(), anyString(),
                anyString(), anyLong(), any(), any(), anyString());
    }
}
