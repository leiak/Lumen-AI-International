package com.lumen.reverse.service;

import com.lumen.reverse.dto.ReverseDtos;

import java.util.List;

/** 退货申请服务（T3 申请/审批 + 状态流转入口）. */
public interface ReturnRequestService {
    /** 创建申请（DRAFT），按 request_id 幂等. */
    ReverseDtos.RequestView create(Long tenantId, ReverseDtos.CreateRequest req);

    /** 提交审批 DRAFT→PENDING_APPROVAL. */
    ReverseDtos.RequestView submit(Long tenantId, Long requestId);

    /** 审批通过 PENDING_APPROVAL→APPROVED（EP-R1）. */
    ReverseDtos.RequestView approve(Long tenantId, Long requestId, ReverseDtos.DecisionRequest decision);

    /** 驳回 PENDING_APPROVAL→REJECTED，理由必填. */
    ReverseDtos.RequestView reject(Long tenantId, Long requestId, ReverseDtos.DecisionRequest decision);

    /** 下发指令 APPROVED→EXECUTING（生成逆向单由 ReturnOrderService 完成）. */
    ReverseDtos.RequestView dispatch(Long tenantId, Long requestId);

    /** 推进到收货 EXECUTING→RECEIVED. */
    ReverseDtos.RequestView markReceived(Long tenantId, Long requestId);

    /** 推进到质检 RECEIVED→INSPECTING. */
    ReverseDtos.RequestView markInspecting(Long tenantId, Long requestId);

    /** 推进到处置完成 INSPECTING→PROCESSED. */
    ReverseDtos.RequestView markProcessed(Long tenantId, Long requestId);

    /** 客户视图：只从 JWT 取 customer_id，跨客户拒绝. */
    ReverseDtos.RequestView getOwned(Long tenantId, Long requestId, Long customerId);

    ReverseDtos.RequestView get(Long tenantId, Long requestId);

    List<ReverseDtos.RequestView> listByCustomer(Long tenantId, Long customerId);

    /** 管理端列表：状态 / 客户可空，id 倒序. */
    List<ReverseDtos.RequestView> list(Long tenantId, String status, Long customerId);
}
