package com.lumen.notification.service;

/** 通知接收目标：一条渠道 + 地址 + 关联用户/客户（4.57）. */
public record NotificationRecipient(String channel, Long userId, Long customerId, String addr) {
}
