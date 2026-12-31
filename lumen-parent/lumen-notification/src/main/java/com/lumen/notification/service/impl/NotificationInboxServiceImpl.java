package com.lumen.notification.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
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
import com.lumen.notification.service.NotificationInboxService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** 站内信消息中心 + 退订偏好实现（4.57）. */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationInboxServiceImpl implements NotificationInboxService {

    private static final String CH_IN_APP = "IN_APP";
    private static final String CH_EMAIL = "EMAIL";
    private static final String CH_SMS = "SMS";

    private final NotificationMessageMapper messageMapper;
    private final NotificationUnsubscribeMapper unsubscribeMapper;
    private final NotificationRecipientMapper recipientMapper;
    private final EventBus eventBus;

    @Override
    public PageResult<NotificationDtos.MessageVO> inbox(Long tenantId, Long userId, long pageNum, long pageSize,
                                                        boolean unreadOnly) {
        Page<NotificationMessage> p = Page.of(pageNum, pageSize);
        LambdaQueryWrapper<NotificationMessage> qw = new LambdaQueryWrapper<NotificationMessage>()
                .eq(NotificationMessage::getTenantId, tenantId)
                .eq(NotificationMessage::getChannel, CH_IN_APP)
                .eq(NotificationMessage::getReceiverUserId, userId)
                .isNull(unreadOnly, NotificationMessage::getReadAt)
                .orderByDesc(NotificationMessage::getId);
        Page<NotificationMessage> res = messageMapper.selectPage(p, qw);
        List<NotificationDtos.MessageVO> records = res.getRecords().stream().map(this::toVO).toList();
        return PageResult.of(records, res.getTotal(), pageNum, pageSize);
    }

    @Override
    public long unreadCount(Long tenantId, Long userId) {
        Long n = messageMapper.selectCount(new LambdaQueryWrapper<NotificationMessage>()
                .eq(NotificationMessage::getTenantId, tenantId)
                .eq(NotificationMessage::getChannel, CH_IN_APP)
                .eq(NotificationMessage::getReceiverUserId, userId)
                .isNull(NotificationMessage::getReadAt));
        return n == null ? 0L : n;
    }

    @Override
    @Transactional
    public NotificationDtos.MessageVO markRead(Long tenantId, Long userId, Long messageId) {
        NotificationMessage msg = messageId == null ? null : messageMapper.selectById(messageId);
        if (msg == null || !Objects.equals(msg.getTenantId(), tenantId)
                || !CH_IN_APP.equals(msg.getChannel())
                || !Objects.equals(msg.getReceiverUserId(), userId)) {
            throw new NotificationException(NotificationErrorCode.INBOX_MESSAGE_NOT_FOUND);
        }
        if (msg.getReadAt() == null) {
            msg.setReadAt(LocalDateTime.now());
            messageMapper.updateById(msg);
            eventBus.publish(NotificationEvent.read(tenantId, msg.getId(), userId));
        }
        return toVO(msg);
    }

    @Override
    @Transactional
    public int markAllRead(Long tenantId, Long userId) {
        UpdateWrapper<NotificationMessage> uw = new UpdateWrapper<NotificationMessage>()
                .set("read_at", LocalDateTime.now())
                .eq("tenant_id", tenantId)
                .eq("channel", CH_IN_APP)
                .eq("receiver_user_id", userId)
                .isNull("read_at");
        Integer updated = messageMapper.update(null, uw);
        return updated == null ? 0 : updated;
    }

    @Override
    @Transactional
    public NotificationDtos.UnsubscribeVO unsubscribe(Long tenantId, Long userId, String channel, String reason) {
        String ch = channel == null ? "" : channel.trim().toUpperCase(Locale.ROOT);
        if (!CH_EMAIL.equals(ch) && !CH_SMS.equals(ch)) {
            throw new NotificationException(NotificationErrorCode.CHANNEL_UNSUPPORTED, "仅支持退订 EMAIL/SMS");
        }
        RecipientUserRow user = recipientMapper.selectUser(tenantId, userId);
        String addr = user == null ? null : (CH_EMAIL.equals(ch) ? user.getEmail() : user.getPhone());
        if (addr == null || addr.isBlank()) {
            throw new NotificationException(NotificationErrorCode.RECEIVER_REQUIRED,
                    "当前用户缺少 " + ch + " 接收地址");
        }
        NotificationUnsubscribe existing = unsubscribeMapper.selectOne(
                new LambdaQueryWrapper<NotificationUnsubscribe>()
                        .eq(NotificationUnsubscribe::getTenantId, tenantId)
                        .eq(NotificationUnsubscribe::getChannel, ch)
                        .eq(NotificationUnsubscribe::getReceiverAddr, addr.trim()));
        if (existing != null) {
            return toUnsubVO(existing);
        }
        LocalDateTime now = LocalDateTime.now();
        NotificationUnsubscribe row = new NotificationUnsubscribe();
        row.setTenantId(tenantId);
        row.setChannel(ch);
        row.setReceiverAddr(addr.trim());
        row.setReason(reason == null || reason.isBlank() ? null : truncate(reason.trim(), 255));
        row.setCreatedAt(now);
        row.setUpdatedAt(now);
        unsubscribeMapper.insert(row);
        return toUnsubVO(row);
    }

    @Override
    public PageResult<NotificationDtos.UnsubscribeVO> pageUnsubscribes(long pageNum, long pageSize,
                                                                       String channel, String keyword) {
        Page<NotificationUnsubscribe> p = Page.of(pageNum, pageSize);
        LambdaQueryWrapper<NotificationUnsubscribe> qw = new LambdaQueryWrapper<>();
        if (channel != null && !channel.isBlank()) {
            qw.eq(NotificationUnsubscribe::getChannel, channel.trim().toUpperCase(Locale.ROOT));
        }
        if (keyword != null && !keyword.isBlank()) {
            qw.like(NotificationUnsubscribe::getReceiverAddr, keyword.trim());
        }
        qw.orderByDesc(NotificationUnsubscribe::getId);
        Page<NotificationUnsubscribe> res = unsubscribeMapper.selectPage(p, qw);
        List<NotificationDtos.UnsubscribeVO> records = res.getRecords().stream().map(this::toUnsubVO).toList();
        return PageResult.of(records, res.getTotal(), pageNum, pageSize);
    }

    @Override
    @Transactional
    public void restoreUnsubscribe(Long id) {
        NotificationUnsubscribe row = id == null ? null : unsubscribeMapper.selectById(id);
        if (row == null) {
            throw new NotificationException(NotificationErrorCode.UNSUBSCRIBE_NOT_FOUND);
        }
        unsubscribeMapper.deleteById(id);
    }

    private NotificationDtos.MessageVO toVO(NotificationMessage msg) {
        NotificationDtos.MessageVO vo = new NotificationDtos.MessageVO();
        BeanUtils.copyProperties(msg, vo);
        return vo;
    }

    private NotificationDtos.UnsubscribeVO toUnsubVO(NotificationUnsubscribe row) {
        NotificationDtos.UnsubscribeVO vo = new NotificationDtos.UnsubscribeVO();
        BeanUtils.copyProperties(row, vo);
        return vo;
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
