package com.lumen.tracking.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/** 里程碑实例 (t_milestone_instance). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_milestone_instance")
public class MilestoneInstance extends BaseEntity {
    private Long orderId;
    private String mileCode;
    private LocalDateTime reachedAt;
    private Long sourceEventId;
    private LocalDateTime slaPlannedAt;
    private String status;
}
