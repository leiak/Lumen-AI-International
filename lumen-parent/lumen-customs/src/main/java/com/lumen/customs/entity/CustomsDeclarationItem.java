package com.lumen.customs.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/** 报关单明细 (t_customs_declaration_item). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_customs_declaration_item")
public class CustomsDeclarationItem extends BaseEntity {
    private Long declarationId;
    private Integer itemNo;
    private String hsCode;
    private String cargoNameCn;
    private String cargoNameEn;
    private String brand;
    private String model;
    private String specs;
    private BigDecimal qty;
    private String unit;
    private BigDecimal unitPrice;
    private BigDecimal totalValue;
    private String currencyCode;
    private String originCountry;
    private BigDecimal taxAmount;
    private String regulationDoc;
    private String docNo;
    private Boolean regulationDocRequired;
    private String regulationCheckResult;
}
