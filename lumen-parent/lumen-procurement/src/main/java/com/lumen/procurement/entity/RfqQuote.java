package com.lumen.procurement.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 4.52 供应商报价，每轮每家一条 (t_rfq_quote). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_rfq_quote")
public class RfqQuote extends BaseEntity {
    private Long rfqId;
    private Integer roundNo;
    private Long supplierId;
    private BigDecimal totalAmount;
    private String currencyCode;
    private Integer leadDays;
    private LocalDate validUntil;
    /** SUBMITTED / WITHDRAWN / AWARDED / NOT_AWARDED */
    private String quoteStatus;
    private Integer revision;
    private String remark;
    private LocalDateTime submittedAt;
}
