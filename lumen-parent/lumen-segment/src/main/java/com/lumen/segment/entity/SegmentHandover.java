package com.lumen.segment.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 段间交接事件 (t_segment_handover). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_segment_handover")
public class SegmentHandover extends BaseEntity {
    private Long orderId;
    private Long fromSegmentId;
    private Long toSegmentId;
    private String handoverType;
    private LocalDateTime eventTime;
    private String location;
    private BigDecimal quantity;
    private String docNo;
    private Integer exceptionFlag;
    private String responsibilityParty;
    private String requestId;
    private String remark;
}
