package com.lumen.notification.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 通知退订偏好（EMAIL/SMS 按地址） (t_notification_unsubscribe, 4.57). */
@Data
@TableName("t_notification_unsubscribe")
public class NotificationUnsubscribe {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long tenantId;
    private String channel;
    private String receiverAddr;
    private String reason;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
