package com.lumen.notification.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lumen.common.api.PageResult;
import com.lumen.extension.outbox.EventBus;
import com.lumen.notification.dto.NotificationDtos;
import com.lumen.notification.entity.NotificationMessage;
import com.lumen.notification.entity.NotificationUnsubscribe;
import com.lumen.notification.entity.RecipientUserRow;
import com.lumen.notification.error.NotificationErrorCode;
import com.lumen.notification.error.NotificationException;
import com.lumen.notification.event.NotificationEvent;
import com.lumen.notification.mapper.NotificationMessageMapper;
import com.lumen.notification.mapper.NotificationRecipientMapper;
import com.lumen.notification.mapper.NotificationUnsubscribeMapper;
import com.lumen.notification.service.impl.NotificationInboxServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 4.57 站内信消息中心 + 退订偏好服务单测. */
@ExtendWith(MockitoExtension.class)
class NotificationInboxServiceTest {

    @Mock private NotificationMessageMapper messageMapper;
    @Mock private NotificationUnsubscribeMapper unsubscribeMapper;
    @Mock private NotificationRecipientMapper recipientMapper;
    @Mock private EventBus eventBus;

    private NotificationInboxServiceImpl svc;

    @BeforeEach
    void setUp() {
        svc = new NotificationInboxServiceImpl(messageMapper, unsubscribeMapper, recipientMapper, eventBus);
    }

    private NotificationMessage msg(long id, long userId, String channel, LocalDateTime readAt) {
        NotificationMessage m = new NotificationMessage();
        m.setId(id);
        m.setTenantId(7L);
        m.setMessageNo("NTF20261231-0001");
        m.setTemplateCode("ORDER_STATUS");
        m.setChannel(channel);
        m.setLocale("zh-CN");
        m.setReceiverUserId(userId);
        m.setReceiverAddr("user:" + userId);
        m.setSubject("委托单 O-1001 状态更新：CONFIRMED");
        m.setContent("您的委托单已确认");
        m.setStatus("SENT");
        m.setRetryCount(0);
        m.setMaxRetry(3);
        m.setReadAt(readAt);
        m.setCreatedAt(LocalDateTime.now());
        return m;
    }

    @Test
    @DisplayName("inbox 分页返回当前用户 IN_APP 消息并映射 VO")
    void inbox_pagesRecords() {
        Page<NotificationMessage> page = new Page<>(1, 20);
        page.setRecords(List.of(msg(9501L, 601L, "IN_APP", null)));
        page.setTotal(1);
        when(messageMapper.selectPage(any(Page.class), any())).thenReturn(page);

        PageResult<NotificationDtos.MessageVO> res = svc.inbox(7L, 601L, 1, 20, true);

        assertThat(res.getTotal()).isEqualTo(1);
        assertThat(res.getRecords()).hasSize(1);
        NotificationDtos.MessageVO vo = res.getRecords().get(0);
        assertThat(vo.getId()).isEqualTo(9501L);
        assertThat(vo.getSubject()).contains("O-1001");
        assertThat(vo.getReadAt()).isNull();
        verify(messageMapper).selectPage(any(Page.class), any(Wrapper.class));
    }

    @Test
    @DisplayName("unreadCount 返回未读条数（null 归零）")
    void unreadCount() {
        when(messageMapper.selectCount(any())).thenReturn(3L);
        assertThat(svc.unreadCount(7L, 601L)).isEqualTo(3L);
        when(messageMapper.selectCount(any())).thenReturn(null);
        assertThat(svc.unreadCount(7L, 601L)).isZero();
    }

    @Test
    @DisplayName("markRead 首次标记：置 read_at、更新、发 notification.message.read 事件")
    void markRead_firstTime() {
        NotificationMessage m = msg(9501L, 601L, "IN_APP", null);
        when(messageMapper.selectById(9501L)).thenReturn(m);

        NotificationDtos.MessageVO vo = svc.markRead(7L, 601L, 9501L);

        assertThat(vo.getReadAt()).isNotNull();
        assertThat(m.getReadAt()).isNotNull();
        verify(messageMapper).updateById(m);
        ArgumentCaptor<NotificationEvent> cap = ArgumentCaptor.forClass(NotificationEvent.class);
        verify(eventBus).publish(cap.capture());
        assertThat(cap.getValue()).isInstanceOf(NotificationEvent.Read.class);
        NotificationEvent.Read read = (NotificationEvent.Read) cap.getValue();
        assertThat(read.getMessageId()).isEqualTo(9501L);
        assertThat(read.getReceiverUserId()).isEqualTo(601L);
    }

    @Test
    @DisplayName("markRead 幂等：已读消息不再更新也不再发事件")
    void markRead_alreadyReadIdempotent() {
        LocalDateTime readAt = LocalDateTime.now().minusMinutes(5);
        NotificationMessage m = msg(9501L, 601L, "IN_APP", readAt);
        when(messageMapper.selectById(9501L)).thenReturn(m);

        NotificationDtos.MessageVO vo = svc.markRead(7L, 601L, 9501L);

        assertThat(vo.getReadAt()).isEqualTo(readAt);
        verify(messageMapper, never()).updateById(any(NotificationMessage.class));
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("markRead 归属校验：不存在/非本人/非 IN_APP 均抛 INBOX_MESSAGE_NOT_FOUND(13007)")
    void markRead_ownershipViolations() {
        when(messageMapper.selectById(9501L)).thenReturn(null);
        assertThatThrownBy(() -> svc.markRead(7L, 601L, 9501L))
                .isInstanceOf(NotificationException.class)
                .satisfies(ex -> assertThat(((NotificationException) ex).getErrorCode())
                        .isEqualTo(NotificationErrorCode.INBOX_MESSAGE_NOT_FOUND));

        when(messageMapper.selectById(9502L)).thenReturn(msg(9502L, 999L, "IN_APP", null));
        assertThatThrownBy(() -> svc.markRead(7L, 601L, 9502L))
                .isInstanceOf(NotificationException.class)
                .satisfies(ex -> assertThat(((NotificationException) ex).getErrorCode())
                        .isEqualTo(NotificationErrorCode.INBOX_MESSAGE_NOT_FOUND));

        when(messageMapper.selectById(9503L)).thenReturn(msg(9503L, 601L, "EMAIL", null));
        assertThatThrownBy(() -> svc.markRead(7L, 601L, 9503L))
                .isInstanceOf(NotificationException.class)
                .satisfies(ex -> assertThat(((NotificationException) ex).getErrorCode())
                        .isEqualTo(NotificationErrorCode.INBOX_MESSAGE_NOT_FOUND));

        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("markAllRead 批量更新未读并返回影响行数")
    void markAllRead_updatesUnread() {
        when(messageMapper.update(isNull(), any())).thenReturn(2);

        int n = svc.markAllRead(7L, 601L);

        assertThat(n).isEqualTo(2);
        verify(messageMapper).update(isNull(), any());
    }

    @Test
    @DisplayName("unsubscribe：按当前用户邮箱写入退订，重复退订幂等返回既有行")
    void unsubscribe_writesAndIdempotent() {
        RecipientUserRow user = new RecipientUserRow();
        user.setUserId(601L);
        user.setEmail("alice@example.com");
        user.setPhone("13800001111");
        when(recipientMapper.selectUser(7L, 601L)).thenReturn(user);
        NotificationUnsubscribe existing = new NotificationUnsubscribe();
        existing.setId(7701L);
        existing.setTenantId(7L);
        existing.setChannel("EMAIL");
        existing.setReceiverAddr("alice@example.com");
        existing.setReason("too many emails");
        existing.setCreatedAt(LocalDateTime.now());
        when(unsubscribeMapper.selectOne(any())).thenReturn(null, existing);

        NotificationDtos.UnsubscribeVO vo = svc.unsubscribe(7L, 601L, "email", "too many emails");

        assertThat(vo.getChannel()).isEqualTo("EMAIL");
        assertThat(vo.getReceiverAddr()).isEqualTo("alice@example.com");
        assertThat(vo.getReason()).isEqualTo("too many emails");
        ArgumentCaptor<NotificationUnsubscribe> cap = ArgumentCaptor.forClass(NotificationUnsubscribe.class);
        verify(unsubscribeMapper).insert(cap.capture());
        assertThat(cap.getValue().getTenantId()).isEqualTo(7L);
        assertThat(cap.getValue().getChannel()).isEqualTo("EMAIL");
        assertThat(cap.getValue().getReceiverAddr()).isEqualTo("alice@example.com");
        assertThat(cap.getValue().getCreatedAt()).isNotNull();

        NotificationDtos.UnsubscribeVO again = svc.unsubscribe(7L, 601L, "EMAIL", null);
        assertThat(again.getId()).isEqualTo(7701L);
        verify(unsubscribeMapper, times(1)).insert(any(NotificationUnsubscribe.class));
    }

    @Test
    @DisplayName("unsubscribe：渠道不支持 13006、用户缺地址 13008")
    void unsubscribe_invalidChannelOrMissingAddress() {
        assertThatThrownBy(() -> svc.unsubscribe(7L, 601L, "IM", null))
                .isInstanceOf(NotificationException.class)
                .satisfies(ex -> assertThat(((NotificationException) ex).getErrorCode())
                        .isEqualTo(NotificationErrorCode.CHANNEL_UNSUPPORTED));

        RecipientUserRow user = new RecipientUserRow();
        user.setUserId(601L);
        user.setEmail(null);
        user.setPhone("13800001111");
        when(recipientMapper.selectUser(7L, 601L)).thenReturn(user);
        assertThatThrownBy(() -> svc.unsubscribe(7L, 601L, "EMAIL", null))
                .isInstanceOf(NotificationException.class)
                .satisfies(ex -> assertThat(((NotificationException) ex).getErrorCode())
                        .isEqualTo(NotificationErrorCode.RECEIVER_REQUIRED));
        verify(unsubscribeMapper, never()).insert(any(NotificationUnsubscribe.class));
    }

    @Test
    @DisplayName("pageUnsubscribes 分页映射；restoreUnsubscribe 物理删除，不存在抛 13005")
    void pageAndRestore() {
        NotificationUnsubscribe row = new NotificationUnsubscribe();
        row.setId(7701L);
        row.setTenantId(7L);
        row.setChannel("SMS");
        row.setReceiverAddr("13800001111");
        row.setReason("stop");
        row.setCreatedAt(LocalDateTime.now());
        Page<NotificationUnsubscribe> page = new Page<>(1, 20);
        page.setRecords(List.of(row));
        page.setTotal(1);
        when(unsubscribeMapper.selectPage(any(Page.class), any())).thenReturn(page);

        PageResult<NotificationDtos.UnsubscribeVO> res = svc.pageUnsubscribes(1, 20, "sms", "138");
        assertThat(res.getTotal()).isEqualTo(1);
        assertThat(res.getRecords().get(0).getChannel()).isEqualTo("SMS");
        assertThat(res.getRecords().get(0).getReceiverAddr()).isEqualTo("13800001111");

        when(unsubscribeMapper.selectById(7701L)).thenReturn(row);
        svc.restoreUnsubscribe(7701L);
        verify(unsubscribeMapper).deleteById(eq(7701L));

        when(unsubscribeMapper.selectById(404L)).thenReturn(null);
        assertThatThrownBy(() -> svc.restoreUnsubscribe(404L))
                .isInstanceOf(NotificationException.class)
                .satisfies(ex -> assertThat(((NotificationException) ex).getErrorCode())
                        .isEqualTo(NotificationErrorCode.UNSUBSCRIBE_NOT_FOUND));
    }
}
