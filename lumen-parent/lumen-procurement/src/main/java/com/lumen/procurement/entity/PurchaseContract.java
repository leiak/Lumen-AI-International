package com.lumen.procurement.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 采购合同 (t_purchase_contract). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_purchase_contract")
public class PurchaseContract extends BaseEntity {
    private String contractNo;
    private Long supplierId;
    private BigDecimal contractAmount;
    private String currencyCode;
    private LocalDate validFrom;
    private LocalDate validTo;
    private String terms;
    private String contractStatus;
}
