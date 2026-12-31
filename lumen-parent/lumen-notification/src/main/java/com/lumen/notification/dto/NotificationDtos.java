package com.lumen.notification.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;

/** 通知消息 / 退订 / 站内信 DTO (4.57). */
public final class NotificationDtos {

    private NotificationDtos() {}

    @Data
    public static class MessageVO {
        private Long id;
        private String messageNo;
        private String templateCode;
        private String channel;
        private String locale;
        private Long receiverUserId;
        private Long receiverCustomerId;
        private String receiverAddr;
        private String bizType;
        private Long bizId;
        private String eventKey;
        private String subject;
        private String content;
        private String payloadJson;
        private String dedupKey;
        private String status;
        private Integer retryCount;
        private Integer maxRetry;
        private LocalDateTime nextRetryAt;
        private String lastError;
        private LocalDateTime sentAt;
        private LocalDateTime readAt;
        private LocalDateTime createdAt;
    }

    @Data
    public static class UnsubscribeVO {
        private Long id;
        private String channel;
        private String receiverAddr;
        private String reason;
        private LocalDateTime createdAt;
    }

    @Data
    public static class UnsubscribeRequest {
        @NotBlank(message = "channel 不能为空")
        private String channel;
        @Size(max = 255, message = "reason 长度不能超过 255")
        private String reason;
    }

    public record UnreadCountVO(long count) {}
    public record ReadAllVO(int updated) {}
}
