package com.lumen.procurement.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/** 4.52 询价需求明细 (t_rfq_item). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_rfq_item")
public class RfqItem extends BaseEntity {
    private Long rfqId;
    private String sku;
    private String itemName;
    private BigDecimal qty;
    private String uom;
}
