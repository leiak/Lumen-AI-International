package com.lumen.cs.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;

/** CRM 工单 SLA 配置（4.66）：租户×优先级 → 响应/解决时限（分钟）。 */
@Data
@TableName("t_ticket_sla_config")
public class TicketSlaConfig {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String priority;
    private Integer responseMinutes;
    private Integer resolveMinutes;
    @TableField(fill = FieldFill.INSERT) private LocalDateTime createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE) private LocalDateTime updatedAt;
    @TableLogic @TableField(select = false, fill = FieldFill.INSERT) private Integer deleted;
    @Version @TableField(fill = FieldFill.INSERT) private Integer version;
}
