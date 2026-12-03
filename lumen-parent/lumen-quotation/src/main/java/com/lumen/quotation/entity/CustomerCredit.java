package com.lumen.quotation.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/** 客户授信额度 (t_customer_credit). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_customer_credit")
public class CustomerCredit extends BaseEntity {
    private Long customerId;
    private BigDecimal creditLimit;
    private BigDecimal creditUsed;
    private BigDecimal creditHold;
    private String currencyCode;
}
