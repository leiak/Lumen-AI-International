package com.lumen.segment.service;

import com.lumen.segment.dto.SegmentDtos;

/** 交接异常跨段回溯责任服务. */
public interface ResponsibilityTraceService {
    /** 由交接事件回溯责任链（只读，不改前序模块）. */
    SegmentDtos.TraceView trace(Long tenantId, Long handoverId);
}
