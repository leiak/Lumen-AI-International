package com.lumen.handling.service;

import com.lumen.handling.dto.HandlingDtos;

import java.util.List;

/** 转运任务服务. */
public interface TransshipmentService {
    /** 创建转运任务：校验委托单/段存在、ts_mode 枚举、request_id 幂等. */
    HandlingDtos.TaskView create(Long tenantId, HandlingDtos.CreateTaskRequest req);

    /** 推进 TS 状态（CAS + ts.* 事件）；TRANSFERRED 时回调段交接端口. */
    HandlingDtos.TaskView advance(Long tenantId, Long taskId, HandlingDtos.AdvanceRequest req);

    HandlingDtos.TaskView get(Long tenantId, Long taskId);

    List<HandlingDtos.TaskView> listByOrder(Long tenantId, Long orderId);

    /** 管理端列表：状态 / 委托单可空，id 倒序. */
    List<HandlingDtos.TaskView> list(Long tenantId, String status, Long orderId);

    /** 门户只读：customerId 只从 JWT 取. */
    List<HandlingDtos.TaskView> listOwned(Long tenantId, Long orderId, Long customerId);

    /**
     * 客户侧单条转运任务详情（Iteration 4.40）：先取任务，再按任务的委托单校验归属。
     *
     * @throws com.lumen.handling.HandlingException NOT_FOUND（任务不存在）/ CUSTOMER_MISMATCH（跨客户）
     */
    HandlingDtos.TaskView getOwned(Long tenantId, Long taskId, Long customerId);
}
