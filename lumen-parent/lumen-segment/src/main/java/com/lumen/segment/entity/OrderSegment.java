package com.lumen.segment.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;

/** 委托单段 (t_order_segment). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_order_segment")
public class OrderSegment extends BaseEntity {
    private Long orderId;
    private Integer segmentNo;
    private String segmentNoLabel;
    private String segmentMode;
    private Long originId;
    private Long destId;
    private Long carrierId;
    private LocalDate etd;
    private LocalDate eta;
    private String segmentStatus;
    private Long handoverEventId;
    private String requestId;
    private String remark;
}
