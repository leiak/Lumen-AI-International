package com.lumen.customs.service;

import com.lumen.customs.entity.CountryRegion;

/** 国家地区主数据查询. */
public interface CountryRegionService {
    CountryRegion getByCode(Long tenantId, String countryCode);
}
