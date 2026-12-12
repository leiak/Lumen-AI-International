package com.lumen.reverse.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/** 逆向明细 (t_return_order_item). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_return_order_item")
public class ReturnOrderItem extends BaseEntity {
    private Long returnOrderId;
    private String sku;
    private BigDecimal qty;
    private String batchNo;
    private String disposition;
    private BigDecimal processedQty;
}
