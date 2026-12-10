package com.lumen.tracking.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/** 异常事件与 SLA (t_exception_event). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_exception_event")
public class ExceptionEvent extends BaseEntity {
    private String exceptionNo;
    private Long orderId;
    private Long trackingEventId;
    private String sourceType;
    private String sourceRef;
    private String exceptionType;
    private String severity;
    private String description;
    private String responsibleParty;
    private String rootCause;
    private String solution;
    private Boolean customerNotified;
    private String status;
    private Long assignee;
    private Integer escalatedLevel;
    private LocalDateTime slaFirstResponseAt;
    private LocalDateTime slaResolveAt;
    private LocalDateTime firstRespondedAt;
    private LocalDateTime resolvedAt;
    private LocalDateTime reopenedAt;
    private LocalDateTime closedAt;
}
