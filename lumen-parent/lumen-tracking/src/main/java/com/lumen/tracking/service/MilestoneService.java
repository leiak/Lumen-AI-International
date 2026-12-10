package com.lumen.tracking.service;

import com.lumen.tracking.entity.TrackingEvent;

/** 标准事件 → 里程碑映射；T4 用空实现占位，T5 落真实映射. */
public interface MilestoneService {
    /** 已发布事件尝试命中里程碑；未命中不抛错. */
    void onPublished(Long tenantId, TrackingEvent event);
}
