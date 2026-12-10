package com.lumen.tracking.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** ETA 预测 (t_eta). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_eta")
public class Eta extends BaseEntity {
    private String relatedBizType;
    private Long relatedBizId;
    private String targetEvent;
    private LocalDateTime predictedAt;
    private LocalDateTime previousPredictedAt;
    private BigDecimal confidence;
    private String sourceModel;
    private String status;
    private LocalDateTime staleAt;
    private LocalDateTime confirmedAt;
}
