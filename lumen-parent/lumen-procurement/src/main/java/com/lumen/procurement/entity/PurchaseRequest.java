package com.lumen.procurement.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 采购申请 (t_purchase_request). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_purchase_request")
public class PurchaseRequest extends BaseEntity {
    private String prNo;
    private String requestId;
    private Long requestedBy;
    private String reqType;
    private BigDecimal budgetAmount;
    private BigDecimal totalAmount;
    private String currencyCode;
    private String requestStatus;
    private Long approverId;
    private LocalDateTime decisionAt;
    private String decisionReason;
    private Long poId;
    private String remark;
}
