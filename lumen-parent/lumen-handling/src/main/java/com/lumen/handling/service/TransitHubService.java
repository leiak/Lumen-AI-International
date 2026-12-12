package com.lumen.handling.service;

import com.lumen.handling.dto.HandlingDtos;

import java.util.List;

/** 中转节点服务. */
public interface TransitHubService {
    List<HandlingDtos.HubView> list(Long tenantId);

    List<HandlingDtos.HubView> available(Long tenantId);

    HandlingDtos.HubView get(Long tenantId, Long hubId);
}
