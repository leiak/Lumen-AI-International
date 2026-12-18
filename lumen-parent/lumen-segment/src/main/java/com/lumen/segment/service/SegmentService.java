package com.lumen.segment.service;

import com.lumen.segment.dto.SegmentDtos;

import java.util.List;

/** 多式联运段服务. */
public interface SegmentService {
    /** 创建段：校验委托单存在、模式枚举、段序号唯一、request_id 幂等. */
    SegmentDtos.View create(Long tenantId, SegmentDtos.CreateRequest req);

    /** 推进段状态（状态 CAS + 事件）. */
    SegmentDtos.View advance(Long tenantId, Long segmentId, SegmentDtos.AdvanceRequest req);

    /** 取消段（从 PENDING/其他允许态）. */
    SegmentDtos.View cancel(Long tenantId, Long segmentId, String reason);

    SegmentDtos.View get(Long tenantId, Long segmentId);

    List<SegmentDtos.View> listByOrder(Long tenantId, Long orderId);

    /** 管理端列表：状态 / 委托单 / 运输模式可空，id 倒序. */
    List<SegmentDtos.View> list(Long tenantId, String status, Long orderId, String mode);

    /** 客户只读视图，customerId 只从 JWT 取. */
    List<SegmentDtos.View> listOwned(Long tenantId, Long orderId, Long customerId);

    /**
     * 客户侧单条段详情（Iteration 4.40）：先取段，再按段的委托单校验归属。
     *
     * @throws com.lumen.segment.SegmentException NOT_FOUND（段不存在）/ CUSTOMER_MISMATCH（跨客户）
     */
    SegmentDtos.View getOwned(Long tenantId, Long segmentId, Long customerId);
}
