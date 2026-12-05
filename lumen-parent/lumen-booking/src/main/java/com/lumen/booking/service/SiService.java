package com.lumen.booking.service;

import com.lumen.booking.dto.SiDtos;

/** 补料服务. */
public interface SiService {
    SiDtos.View get(Long tenantId, Long siId);
    SiDtos.View createDraft(Long tenantId, SiDtos.CreateRequest request);
    SiDtos.View submit(Long tenantId, Long siId);
    SiDtos.View confirm(Long tenantId, Long siId);
    SiDtos.View reject(Long tenantId, Long siId, String reason);
    SiDtos.View complete(Long tenantId, Long siId);
}
