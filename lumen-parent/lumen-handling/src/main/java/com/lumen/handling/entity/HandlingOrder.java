package com.lumen.handling.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/** 装卸作业单 (t_handling_order). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_handling_order")
public class HandlingOrder extends BaseEntity {
    private String handlingNo;
    private Long transshipmentTaskId;
    private String workType;
    private Long resourceId;
    private Long handlerId;
    private String hdStatus;
    private LocalDateTime startedAt;
    private LocalDateTime completedAt;
    private String remark;
}
