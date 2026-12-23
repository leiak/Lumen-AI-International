package com.lumen.procurement.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 4.50 采购质量扣款单 (t_quality_claim). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_quality_claim")
public class QualityClaim extends BaseEntity {
    private String claimNo;
    private Long poId;
    private Long supplierId;
    private Long payableId;
    private String sku;
    private String itemName;
    private String qualityStatus;
    private BigDecimal claimQty;
    private BigDecimal unitPrice;
    private BigDecimal penaltyRate;
    private BigDecimal claimAmount;
    private String currencyCode;
    private String reason;
    /** DRAFT / SUBMITTED / APPROVED / SETTLED / REJECTED */
    private String status;
    private String rejectReason;
    private LocalDateTime submittedAt;
    private LocalDateTime approvedAt;
    private LocalDateTime settledAt;
}
