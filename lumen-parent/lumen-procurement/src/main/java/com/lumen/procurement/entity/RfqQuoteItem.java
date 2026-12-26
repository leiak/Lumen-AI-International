package com.lumen.procurement.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/** 4.52 报价明细 (t_rfq_quote_item). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_rfq_quote_item")
public class RfqQuoteItem extends BaseEntity {
    private Long quoteId;
    private String sku;
    private String itemName;
    private BigDecimal qty;
    private BigDecimal unitPrice;
    private BigDecimal amount;
    private String uom;
}
