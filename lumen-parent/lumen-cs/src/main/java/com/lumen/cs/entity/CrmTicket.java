package com.lumen.cs.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/** CRM 服务工单 (t_crm_ticket), Iteration 4.61. */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_crm_ticket")
public class CrmTicket extends BaseEntity {
    private String ticketNo;
    private String title;
    private String description;
    private String ticketType;
    private String source;
    private String priority;
    private String status;
    private Long customerId;
    private Long orderId;
    private Long exceptionId;
    private Long assigneeId;
    private String assigneeName;
    private Boolean escalated;
    private Integer escalationLevel;
    private String resolution;
    private Integer satisfactionRating;
    private String satisfactionComment;
    private LocalDateTime ratedAt;
    private LocalDateTime assignedAt;
    private LocalDateTime startedAt;
    private LocalDateTime resolvedAt;
    private LocalDateTime closedAt;
    private LocalDateTime cancelledAt;
    private String cancelReason;
    private Long createdBy;
    private String createdByName;
}
