package com.lumen.segment.service;

import com.lumen.segment.dto.SegmentDtos;

import java.util.List;

/** 段间交接服务. */
public interface HandoverService {
    /** 记录交接：request_id 幂等、段归属校验、落库、回填 handover_event_id、发事件. */
    SegmentDtos.HandoverView record(Long tenantId, SegmentDtos.HandoverRequest req);

    List<SegmentDtos.HandoverView> listByOrder(Long tenantId, Long orderId);

    SegmentDtos.HandoverView get(Long tenantId, Long handoverId);
}
