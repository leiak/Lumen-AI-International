package com.lumen.quotation.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 运价库 (t_base_rate). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_base_rate")
public class BaseRate extends BaseEntity {
    private String rateType;
    private Long carrierId;
    private String originPort;
    private String destPort;
    private String containerType;
    private BigDecimal minWeightKg;
    private BigDecimal maxWeightKg;
    private BigDecimal minVolumeCbm;
    private BigDecimal maxVolumeCbm;
    private BigDecimal basePrice;
    private String currencyCode;
    private LocalDate validFrom;
    private LocalDate validTo;
    private String contractNo;
}
