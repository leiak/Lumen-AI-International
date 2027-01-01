package com.lumen.cs.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** CRM 工单处理流水 (t_crm_ticket_log), Iteration 4.61. */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_crm_ticket_log")
public class CrmTicketLog extends BaseEntity {
    private Long ticketId;
    private String action;
    private String fromStatus;
    private String toStatus;
    private Long operatorId;
    private String operatorName;
    private String content;
}
