package com.lumen.tracking.service.impl;

import com.lumen.tracking.service.NormalizationHook;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Map;

/** 默认字典：原始事件类型 → 标准事件类型；可按租户/承运人扩展替换. */
@Component
public class DefaultNormalizationHook implements NormalizationHook {

    private static final Map<String, String> DICT = Map.ofEntries(
            Map.entry("SHIPPED", "SHIPPED"),
            Map.entry("已装船", "SHIPPED"),
            Map.entry("LOADED", "SHIPPED"),
            Map.entry("IN_TRANSIT", "IN_TRANSIT"),
            Map.entry("在途", "IN_TRANSIT"),
            Map.entry("DEPARTED", "IN_TRANSIT"),
            Map.entry("ARRIVED", "ARRIVAL_PORT"),
            Map.entry("已到港", "ARRIVAL_PORT"),
            Map.entry("CLEARED", "CUSTOMS_RELEASED"),
            Map.entry("放行", "CUSTOMS_RELEASED"),
            Map.entry("DELIVERING", "OUT_FOR_DELIVERY"),
            Map.entry("派送", "OUT_FOR_DELIVERY"),
            Map.entry("SIGNED", "DELIVERED"),
            Map.entry("签收", "DELIVERED")
    );

    @Override
    public String normalize(String rawType) {
        if (rawType == null || rawType.isBlank()) return null;
        String key = rawType.trim().toUpperCase(Locale.ROOT);
        return DICT.getOrDefault(key, key);
    }
}
