package com.lumen.procurement.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/** 采购订单明细 (t_purchase_order_item). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_purchase_order_item")
public class PurchaseOrderItem extends BaseEntity {
    private Long poId;
    private String sku;
    private String itemName;
    private BigDecimal qty;
    private BigDecimal unitPrice;
    private BigDecimal amount;
    private BigDecimal receivedQty;
    private String qualityStatus;
    private String uom;
    private String remark;
}
