package com.lumen.customs.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.customs.entity.HsCode;
import com.lumen.customs.mapper.HsCodeMapper;
import com.lumen.customs.service.HsCodeService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

/** 按生效日期与版本号取最新有效 HS 记录. */
@Service
@RequiredArgsConstructor
public class HsCodeServiceImpl implements HsCodeService {

    private final HsCodeMapper mapper;

    @Override
    public HsCode findActive(Long tenantId, String hsCode) {
        if (hsCode == null || hsCode.isBlank()) return null;
        List<HsCode> rows = mapper.selectList(new LambdaQueryWrapper<HsCode>()
                .eq(HsCode::getTenantId, tenantId)
                .eq(HsCode::getHsCode, hsCode.trim())
                .le(HsCode::getEffectiveFrom, LocalDate.now()));
        return rows.stream()
                .sorted(Comparator.comparing(HsCode::getEffectiveFrom).reversed()
                        .thenComparing(HsCode::getHsVersion, Comparator.reverseOrder()))
                .findFirst().orElse(null);
    }
}
