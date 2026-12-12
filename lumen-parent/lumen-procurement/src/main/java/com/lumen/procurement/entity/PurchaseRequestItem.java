package com.lumen.procurement.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/** 采购申请明细 (t_purchase_request_item). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_purchase_request_item")
public class PurchaseRequestItem extends BaseEntity {
    private Long prId;
    private String sku;
    private String itemName;
    private BigDecimal qty;
    private BigDecimal unitPrice;
    private BigDecimal amount;
    private String uom;
}
