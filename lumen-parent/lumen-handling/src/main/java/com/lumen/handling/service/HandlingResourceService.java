package com.lumen.handling.service;

import com.lumen.handling.dto.HandlingDtos;

import java.util.List;

/** 装卸资源服务（EP-T1 资源调度）. */
public interface HandlingResourceService {
    /** 占用资源：CAS res_status IDLE→OCCUPIED，防冲突；同 request_id 幂等. */
    HandlingDtos.ResourceView occupy(Long tenantId, HandlingDtos.OccupyRequest req);

    /** 释放资源：CAS OCCUPIED→IDLE，清空 occupied_by. */
    HandlingDtos.ResourceView release(Long tenantId, Long resourceId, String requestId);

    List<HandlingDtos.ResourceView> availableByHub(Long tenantId, Long hubId);

    HandlingDtos.ResourceView get(Long tenantId, Long resourceId);
}
