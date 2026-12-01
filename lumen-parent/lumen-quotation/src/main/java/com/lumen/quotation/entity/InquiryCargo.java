package com.lumen.quotation.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/** 询价货物明细 (t_inquiry_cargo). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_inquiry_cargo")
public class InquiryCargo extends BaseEntity {
    private Long inquiryId;
    private String cargoNameCn;
    private String cargoNameEn;
    private String hsCode;
    private String pkgType;
    private BigDecimal qty;
    private String unit;
    private BigDecimal weightKg;
    private BigDecimal volumeCbm;
    private BigDecimal lengthCm;
    private BigDecimal widthCm;
    private BigDecimal heightCm;
    @TableField("is_stackable")
    private Boolean stackable;
    private BigDecimal cargoValue;
    private String currencyCode;
    private String remark;
}
