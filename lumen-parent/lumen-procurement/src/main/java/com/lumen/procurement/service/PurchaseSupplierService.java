package com.lumen.procurement.service;

import com.lumen.procurement.dto.ProcurementDtos;

import java.util.List;

/** 采购供应商服务. */
public interface PurchaseSupplierService {
    ProcurementDtos.SupplierView create(Long tenantId, ProcurementDtos.CreateSupplierRequest req);

    ProcurementDtos.SupplierView changeStatus(Long tenantId, Long supplierId, String status);

    ProcurementDtos.SupplierView get(Long tenantId, Long supplierId);

    List<ProcurementDtos.SupplierView> list(Long tenantId, String status);
}
