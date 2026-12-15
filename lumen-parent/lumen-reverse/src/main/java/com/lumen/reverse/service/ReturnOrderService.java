package com.lumen.reverse.service;

import com.lumen.reverse.dto.ReverseDtos;

import java.util.List;

/** 逆向单服务（T4 生成/收货/质检处置）. */
public interface ReturnOrderService {
    /** 由申请下发指令时生成逆向单（按 requestRef 幂等）. */
    ReverseDtos.OrderView generate(Long tenantId, Long requestId);

    /** 收货验收 PENDING_RECEIVE→RECEIVED，落明细. */
    ReverseDtos.OrderView receive(Long tenantId, Long orderId, ReverseDtos.ReceiveRequest req);

    /** 质检开始 RECEIVED→INSPECTING. */
    ReverseDtos.OrderView inspect(Long tenantId, Long orderId, Long inspectedBy);

    /** 处置 INSPECTING→RESTOCKED/REPAIRED/SCRAPPED，落 inspection + 明细 disposition. */
    ReverseDtos.OrderView dispose(Long tenantId, Long orderId, ReverseDtos.DisposeRequest req);

    ReverseDtos.OrderView get(Long tenantId, Long orderId);
    List<ReverseDtos.OrderView> listByRequest(Long tenantId, Long requestId);

    /** 管理端列表：状态 / 退货申请可空，id 倒序. */
    List<ReverseDtos.OrderView> list(Long tenantId, String status, Long requestId);

    /** 质检处置记录 (按 id 升序). */
    List<ReverseDtos.InspectionView> inspections(Long tenantId, Long orderId);

    /** 处置闭环后关单 RESTOCKED/REPAIRED/SCRAPPED→CLOSED（发 rv.closed）. */
    ReverseDtos.OrderView close(Long tenantId, Long orderId);
}
