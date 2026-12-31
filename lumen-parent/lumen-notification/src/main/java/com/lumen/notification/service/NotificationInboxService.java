package com.lumen.notification.service;

import com.lumen.common.api.PageResult;
import com.lumen.notification.dto.NotificationDtos;

/** 站内信消息中心 + 退订偏好（4.57）. */
public interface NotificationInboxService {

    PageResult<NotificationDtos.MessageVO> inbox(Long tenantId, Long userId, long pageNum, long pageSize,
                                                 boolean unreadOnly);

    long unreadCount(Long tenantId, Long userId);

    NotificationDtos.MessageVO markRead(Long tenantId, Long userId, Long messageId);

    int markAllRead(Long tenantId, Long userId);

    NotificationDtos.UnsubscribeVO unsubscribe(Long tenantId, Long userId, String channel, String reason);

    PageResult<NotificationDtos.UnsubscribeVO> pageUnsubscribes(long pageNum, long pageSize,
                                                                String channel, String keyword);

    void restoreUnsubscribe(Long id);
}
