package com.lumen.tracking.service;

import com.lumen.tracking.dto.TrackingDtos;

/** ETA 生命周期：生成 / 刷新 / 失效 / 确认. */
public interface EtaService {
    TrackingDtos.EtaView generate(Long tenantId, TrackingDtos.EtaRequest request);

    TrackingDtos.EtaView refresh(Long tenantId, TrackingDtos.EtaRequest request);

    TrackingDtos.EtaView confirm(Long tenantId, Long etaId);

    TrackingDtos.EtaView get(Long tenantId, Long etaId);

    /** 扫描超过 stale 阈值的未确认 ETA，CAS 标失效并发布事件；返回处理条数. */
    int scanStale();
}
