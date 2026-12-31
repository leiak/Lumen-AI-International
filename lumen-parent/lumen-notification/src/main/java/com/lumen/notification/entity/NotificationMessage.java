package com.lumen.notification.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/** 通知消息（发送管道 / 站内信 / 重试） (t_notification_message, 4.57). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_notification_message")
public class NotificationMessage extends BaseEntity {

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
    /** 置空语义：重试成功/手工重试必须把 next_retry_at 清成 NULL（默认 NOT_NULL 策略会跳过 null 字段）. */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LocalDateTime nextRetryAt;
    /** 置空语义：重试成功必须把 last_error 清成 NULL. */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String lastError;
    private LocalDateTime sentAt;
    private LocalDateTime readAt;
}
