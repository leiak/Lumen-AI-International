package com.lumen.handling.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/** 转运任务 (t_transshipment_task). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_transshipment_task")
public class TransshipmentTask extends BaseEntity {
    private String taskNo;
    private Long orderId;
    private Long fromSegmentId;
    private Long toSegmentId;
    private Long transitHubId;
    private String tsMode;
    private String tsStatus;
    private Long resourceId;
    private LocalDateTime plannedAt;
    private LocalDateTime actualAt;
    private String requestId;
    private String remark;
}
