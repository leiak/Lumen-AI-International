package com.lumen.customs.service;

import com.lumen.customs.dto.CustomsDtos;

import java.util.List;

/** 报关单生命周期服务. */
public interface CustomsDeclarationService {
    CustomsDtos.View create(Long tenantId, CustomsDtos.CreateRequest request);

    CustomsDtos.View get(Long tenantId, Long declarationId);

    CustomsDtos.View preSubmit(Long tenantId, Long declarationId);

    CustomsDtos.View submit(Long tenantId, Long declarationId);

    CustomsDtos.View inspect(Long tenantId, Long declarationId, String result);

    CustomsDtos.View release(Long tenantId, Long declarationId);

    CustomsDtos.View reject(Long tenantId, Long declarationId, String reason);

    CustomsDtos.View close(Long tenantId, Long declarationId);

    CustomsDtos.View cancel(Long tenantId, Long declarationId, String reason);

    CustomsDtos.View voided(Long tenantId, Long declarationId, String reason);

    CustomsDtos.View returnToDraft(Long tenantId, Long declarationId, String reason);

    /** 4.41：RETURNED → DRAFT 显式「重新编辑」入口（复用 customs.returned 事件）. */
    CustomsDtos.View redraft(Long tenantId, Long declarationId, String reason);

    /** 4.41：INSPECTING → INSPECTION_EXCEPTION 查验异常登记（发布 customs.inspection_exception）. */
    CustomsDtos.View inspectException(Long tenantId, Long declarationId, String reason);

    List<CustomsDtos.View> listByOrder(Long tenantId, Long orderId);

    /** 管理端报关单列表（Iteration 4.23）：按状态与委托单过滤，id 倒序；空白参数忽略. */
    List<CustomsDtos.View> list(Long tenantId, String status, Long orderId);
}
