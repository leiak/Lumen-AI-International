package com.lumen.notification.error;

import com.lumen.common.error.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum NotificationErrorCode implements ErrorCode {
    TEMPLATE_NOT_FOUND(13001, "通知模板不存在", 404),
    CHANNEL_PROVIDER_MISSING(13002, "渠道提供者未配置", 500),
    MESSAGE_NOT_FOUND(13003, "通知消息不存在", 404),
    MESSAGE_STATE_INVALID(13004, "通知消息当前状态不可重试", 409),
    UNSUBSCRIBE_NOT_FOUND(13005, "退订记录不存在", 404),
    CHANNEL_UNSUPPORTED(13006, "不支持的渠道", 400),
    INBOX_MESSAGE_NOT_FOUND(13007, "消息不存在或不属于当前用户", 404),
    RECEIVER_REQUIRED(13008, "当前用户缺少该渠道的接收地址", 400);

    private final int code;
    private final String message;
    private final int httpStatus;
}
