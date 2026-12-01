package com.lumen.quotation.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 附加费库 (t_surcharge). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_surcharge")
public class Surcharge extends BaseEntity {
    private String surchargeCode;
    private String name;
    private Long carrierId;
    private String portId;
    private String routeFrom;
    private String routeTo;
    private String calcType;
    private BigDecimal amount;
    private String currencyCode;
    private LocalDate validFrom;
    private LocalDate validTo;
}
