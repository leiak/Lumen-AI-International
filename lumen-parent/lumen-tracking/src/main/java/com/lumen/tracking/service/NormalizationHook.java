package com.lumen.tracking.service;

/** EP-5 归一化扩展点：原始事件类型 → 标准事件类型；返回 null/空串表示不可信，走丢弃. */
public interface NormalizationHook {
    String normalize(String rawType);
}
