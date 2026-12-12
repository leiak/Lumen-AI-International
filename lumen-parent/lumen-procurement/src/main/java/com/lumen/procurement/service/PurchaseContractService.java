package com.lumen.procurement.service;

import com.lumen.procurement.dto.ProcurementDtos;

import java.util.List;

/** 采购合同服务. */
public interface PurchaseContractService {
    ProcurementDtos.ContractView create(Long tenantId, ProcurementDtos.CreateContractRequest req);

    ProcurementDtos.ContractView activate(Long tenantId, Long contractId);

    ProcurementDtos.ContractView expire(Long tenantId, Long contractId);

    ProcurementDtos.ContractView voidContract(Long tenantId, Long contractId);

    ProcurementDtos.ContractView get(Long tenantId, Long contractId);

    List<ProcurementDtos.ContractView> listBySupplier(Long tenantId, Long supplierId);
}
