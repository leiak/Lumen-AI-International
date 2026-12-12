package com.lumen.procurement.service;

import com.lumen.procurement.dto.ProcurementDtos;

import java.util.List;

/** 采购申请服务（创建/提交/审批/驳回/转单）. */
public interface PurchaseRequestService {
    ProcurementDtos.RequestView create(Long tenantId, ProcurementDtos.CreateRequestRequest req);

    ProcurementDtos.RequestView submit(Long tenantId, Long requestId);

    ProcurementDtos.RequestView approve(Long tenantId, Long requestId, ProcurementDtos.DecisionRequest decision);

    ProcurementDtos.RequestView reject(Long tenantId, Long requestId, ProcurementDtos.DecisionRequest decision);

    ProcurementDtos.RequestView get(Long tenantId, Long requestId);

    List<ProcurementDtos.RequestView> list(Long tenantId, String status);
}
