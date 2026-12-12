package com.lumen.procurement.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 采购订单 (t_purchase_order). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_purchase_order")
public class PurchaseOrder extends BaseEntity {
    private String poNo;
    private Long prId;
    private Long supplierId;
    private Long contractId;
    private String poStatus;
    private BigDecimal orderAmount;
    private String currencyCode;
    private LocalDate eta;
    private LocalDateTime receivedAt;
    private String cancelReason;
    private String remark;
}
