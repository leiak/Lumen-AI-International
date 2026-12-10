package com.lumen.tracking.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/** 跟踪事件：EP-5 归一化管道的落库行 (t_tracking_event). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_tracking_event")
public class TrackingEvent extends BaseEntity {
    private String eventNo;
    private String sourceType;
    private String sourceEventId;
    private String requestId;
    private Long orderId;
    private Long bookingId;
    private String containerNo;
    private String businessKey;
    private String rawType;
    private String eventType;
    private LocalDateTime eventTime;
    private String description;
    private String payloadJson;
    private String pipelineStatus;
    private LocalDateTime normalizedAt;
    private LocalDateTime publishedAt;
    private String discardedReason;
    private String mileCode;
    private Long milestoneInstanceId;
    private Long exceptionEventId;
}
