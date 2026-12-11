package com.lumen.customs.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.customs.entity.CountryRegion;
import com.lumen.customs.mapper.CountryRegionMapper;
import com.lumen.customs.service.CountryRegionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 按 ISO 国家码查询地区. */
@Service
@RequiredArgsConstructor
public class CountryRegionServiceImpl implements CountryRegionService {

    private final CountryRegionMapper mapper;

    @Override
    public CountryRegion getByCode(Long tenantId, String countryCode) {
        if (countryCode == null || countryCode.isBlank()) return null;
        return mapper.selectOne(new LambdaQueryWrapper<CountryRegion>()
                .eq(CountryRegion::getTenantId, tenantId)
                .eq(CountryRegion::getCountryCode, countryCode.trim().toUpperCase()));
    }
}
