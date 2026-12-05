package com.lumen.booking.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/** 提单货物明细 (t_bl_cargo). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_bl_cargo")
public class BlCargo extends BaseEntity {
    private Long blId;
    private String marks;
    private String cargoDesc;
    private BigDecimal pkgs;
    private String pkgType;
    private BigDecimal weightKg;
    private BigDecimal volumeCbm;
    private String hsCode;
    private BigDecimal cargoValue;
    private String currencyCode;
}
