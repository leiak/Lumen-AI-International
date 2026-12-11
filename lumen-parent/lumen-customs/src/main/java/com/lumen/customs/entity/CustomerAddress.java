package com.lumen.customs.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/** 客户地址库 (t_customer_address). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_customer_address")
public class CustomerAddress extends BaseEntity {
    private Long customerId;
    private String addressType;
    private String addressName;
    private String country;
    private String province;
    private String city;
    private String address;
    private String contactName;
    private String contactPhone;
    private BigDecimal longitude;
    private BigDecimal latitude;
    private Boolean isDefault;
}
