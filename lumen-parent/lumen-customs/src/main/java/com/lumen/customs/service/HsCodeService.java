package com.lumen.customs.service;

import com.lumen.customs.entity.HsCode;

/** HS 主数据查询：返回当前有效版本. */
public interface HsCodeService {
    HsCode findActive(Long tenantId, String hsCode);
}
