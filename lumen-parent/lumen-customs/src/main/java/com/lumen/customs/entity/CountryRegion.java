package com.lumen.customs.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 国家地区主数据 (t_country_region). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_country_region")
public class CountryRegion extends BaseEntity {
    private String countryCode;
    private String countryNameCn;
    private String countryNameEn;
    private String region;
    private String timezone;
    private String currencyCode;
}
