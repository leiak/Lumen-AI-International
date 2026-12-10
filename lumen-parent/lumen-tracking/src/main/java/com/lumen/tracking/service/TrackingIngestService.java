package com.lumen.tracking.service;

import com.lumen.tracking.dto.TrackingDtos;

import java.util.List;

/** 跟踪事件入站与查询. */
public interface TrackingIngestService {
    /** EP-5 入站：幂等落 RAW → 归一化 → 发布/丢弃. */
    TrackingDtos.EventView ingest(Long tenantId, TrackingDtos.IngestRequest request);

    TrackingDtos.EventView get(Long tenantId, Long eventId);

    List<TrackingDtos.EventView> timeline(Long tenantId, Long orderId);
}
