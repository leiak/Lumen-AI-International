package com.lumen.handling.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/** 中转节点 (t_transit_hub). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_transit_hub")
public class TransitHub extends BaseEntity {
    private String hubNo;
    private String hubName;
    private String hubType;
    private String country;
    private String region;
    private String address;
    private BigDecimal capacity;
    private String hubStatus;
}
