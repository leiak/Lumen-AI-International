package com.lumen.customs.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;

/** HS 编码主数据 (t_hs_code). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_hs_code")
public class HsCode extends BaseEntity {
    private String hsCode;
    private String descriptionCn;
    private String descriptionEn;
    private String unit;
    private BigDecimal importTaxRate;
    private BigDecimal exportTaxRate;
    private BigDecimal vatRate;
    private String regulationDoc;
    private Boolean isDangerous;
    private Boolean isSpecial;
    private String hsVersion;
    private LocalDate effectiveFrom;
    private Boolean preclassifyFlag;
}
