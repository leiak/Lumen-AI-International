package com.lumen.segment.service;

import com.lumen.segment.dto.SegmentDtos;

import java.util.List;

/** 段状态合并服务：只读派生整体联运状态，不写 t_order. */
public interface SegmentMergeService {
    /** 由各段状态归约出整体状态. */
    SegmentDtos.OverallView merge(Long tenantId, Long orderId);
}
