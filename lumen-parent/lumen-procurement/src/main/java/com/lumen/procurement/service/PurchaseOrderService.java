package com.lumen.procurement.service;

import com.lumen.procurement.dto.ProcurementDtos;

import java.util.List;

/** 采购订单服务（转单/提交/确认/取消/收货/关单）. */
public interface PurchaseOrderService {
    /** 由已批准的采购申请转单；按 pr_id 幂等. */
    ProcurementDtos.OrderView createFromRequest(Long tenantId, Long requestId,
                                                ProcurementDtos.ConvertRequest req);

    ProcurementDtos.OrderView submit(Long tenantId, Long orderId);

    ProcurementDtos.OrderView confirm(Long tenantId, Long orderId);

    ProcurementDtos.OrderView cancel(Long tenantId, Long orderId, ProcurementDtos.CancelRequest req);

    ProcurementDtos.OrderView receive(Long tenantId, Long orderId, ProcurementDtos.ReceiveRequest req);

    ProcurementDtos.OrderView close(Long tenantId, Long orderId);

    ProcurementDtos.OrderView get(Long tenantId, Long orderId);

    List<ProcurementDtos.OrderView> listBySupplier(Long tenantId, Long supplierId, String status);
}
