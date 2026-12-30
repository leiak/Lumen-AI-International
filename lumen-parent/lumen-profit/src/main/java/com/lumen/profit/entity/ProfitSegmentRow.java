package com.lumen.profit.entity;

import lombok.Data;

/** 可分摊段只读投影（4.56）: 非 CANCELLED 段. */
@Data
public class ProfitSegmentRow {
    private Long id;
    private Integer segmentNo;
    private String segmentNoLabel;
    private String segmentMode;
    private Long carrierId;
    private String segmentStatus;
}
