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

    /** 4.42 全量资源列表（含占用中），可按枢纽与状态筛选；不加 res_status=IDLE 条件。 */
    List<HandlingDtos.ResourceView> list(Long tenantId, Long hubId, String status);

    /** 4.42 新建资源：编号/类型必填，编号唯一，枢纽存在，固定 IDLE。 */
    HandlingDtos.ResourceView create(Long tenantId, HandlingDtos.ResourceUpsertRequest req);

    /** 4.42 更新资源：非空字段覆盖；不改编号、状态与占用方。 */
    HandlingDtos.ResourceView update(Long tenantId, Long resourceId, HandlingDtos.ResourceUpsertRequest req);

    /** 4.42 逻辑删除资源：非 IDLE 或已有占用方时抛 RESOURCE_IN_USE。 */
    void delete(Long tenantId, Long resourceId);
}
