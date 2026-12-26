package com.lumen.procurement.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 4.52 采购询比价单 (t_rfq). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_rfq")
public class Rfq extends BaseEntity {
    private String rfqNo;
    private String title;
    private Long prId;
    private String currencyCode;
    private Integer currentRound;
    private LocalDateTime deadline;
    /** DRAFT / OPEN / CLOSED / AWARDED / CANCELLED */
    private String rfqStatus;
    private Long awardedQuoteId;
    private Long awardedSupplierId;
    private BigDecimal awardedAmount;
    private Long poId;
    private String cancelReason;
    private String remark;
}
