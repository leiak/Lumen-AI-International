package com.lumen.quotation.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/** 报价费用项 (t_quotation_item). 发送后视为不可变快照. */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_quotation_item")
public class QuotationItem extends BaseEntity {
    private Long quotationId;
    private String feeType;
    private String feeName;
    private String feeCategory;
    private String calcBasis;
    private BigDecimal qty;
    private BigDecimal unitPrice;
    private BigDecimal amount;
    private String currencyCode;
    private Long supplierId;
    private BigDecimal costUnitPrice;
    private BigDecimal costAmount;
    private String rateSource;
    @TableField("is_mandatory")
    private Boolean mandatory;
    @TableField("is_tax_included")
    private Boolean taxIncluded;
    private String remark;
}
