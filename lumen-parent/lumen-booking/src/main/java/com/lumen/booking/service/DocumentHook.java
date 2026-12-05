package com.lumen.booking.service;

/** EP-4: 单证生成扩展点. 本轮只留接口与明确不支持的默认实现. */
public interface DocumentHook {
    byte[] render(DocumentRequest request);

    record DocumentRequest(Long tenantId, String documentType, Long documentId) {}
}
