package com.lumen.tracking.service.impl;

import com.lumen.tracking.entity.TrackingEvent;
import com.lumen.tracking.service.MilestoneService;
import org.springframework.stereotype.Service;

/** T4 占位：里程碑映射在 T5 实现. */
@Service
public class MilestoneServiceImpl implements MilestoneService {
    @Override
    public void onPublished(Long tenantId, TrackingEvent event) {
        // T5 落真实映射，当前保持无副作用。
    }
}
