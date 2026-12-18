package com.lumen.handling.service;

import com.lumen.handling.dto.HandlingDtos;

import java.util.List;

/** 中转节点服务. */
public interface TransitHubService {
    List<HandlingDtos.HubView> list(Long tenantId);

    List<HandlingDtos.HubView> available(Long tenantId);

    HandlingDtos.HubView get(Long tenantId, Long hubId);

    /** 4.42 新建枢纽：hubNo/hubName 必填，编号唯一，默认 YARD / NORMAL。 */
    HandlingDtos.HubView create(Long tenantId, HandlingDtos.HubUpsertRequest req);

    /** 4.42 更新枢纽：非空字段覆盖，编号不可改。 */
    HandlingDtos.HubView update(Long tenantId, Long hubId, HandlingDtos.HubUpsertRequest req);

    /** 4.42 逻辑删除枢纽：仍有资源或转运任务引用时抛 HUB_IN_USE。 */
    void delete(Long tenantId, Long hubId);
}
