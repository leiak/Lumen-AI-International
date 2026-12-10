package com.lumen.tracking.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.tracking.entity.MilestoneInstance;
import com.lumen.tracking.entity.TrackingEvent;
import com.lumen.tracking.mapper.MilestoneInstanceMapper;
import com.lumen.tracking.mapper.TrackingEventMapper;
import com.lumen.tracking.service.MilestoneService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Map;

/** 标准事件 → 里程碑映射：命中则 upsert 实例并发布事件；不改委托单状态. */
@Service
@RequiredArgsConstructor
public class MilestoneServiceImpl implements MilestoneService {

    private static final Map<String, String> EVENT_TO_MILESTONE = Map.of(
            "SHIPPED", "M-04",
            "IN_TRANSIT", "M-05",
            "ARRIVAL_PORT", "M-06",
            "CUSTOMS_RELEASED", "M-07",
            "OUT_FOR_DELIVERY", "M-08",
            "DELIVERED", "M-09"
    );

    private final MilestoneInstanceMapper milestoneMapper;
    private final TrackingEventMapper trackingMapper;
    private final EventBus eventBus;

    @Override
    public void onPublished(Long tenantId, TrackingEvent event) {
        String standard = event.getEventType();
        String mileCode = standard == null ? null : EVENT_TO_MILESTONE.get(standard);
        if (mileCode == null || event.getOrderId() == null) {
            return;
        }

        MilestoneInstance existing = milestoneMapper.selectOne(new LambdaQueryWrapper<MilestoneInstance>()
                .eq(MilestoneInstance::getTenantId, tenantId)
                .eq(MilestoneInstance::getOrderId, event.getOrderId())
                .eq(MilestoneInstance::getMileCode, mileCode));

        Long milestoneInstanceId;
        if (existing == null) {
            MilestoneInstance row = new MilestoneInstance();
            row.setTenantId(tenantId);
            row.setOrderId(event.getOrderId());
            row.setMileCode(mileCode);
            row.setReachedAt(event.getEventTime());
            row.setSourceEventId(event.getId());
            row.setStatus("REACHED");
            milestoneMapper.insert(row);
            milestoneInstanceId = row.getId();
            eventBus.publish(com.lumen.tracking.event.TrackingEvent.of(
                    com.lumen.tracking.event.TrackingEvent.MILESTONE_REACHED,
                    tenantId, milestoneInstanceId, event.getOrderId(), mileCode, standard));
        } else {
            milestoneInstanceId = existing.getId();
        }

        trackingMapper.update(null, new LambdaUpdateWrapper<TrackingEvent>()
                .eq(TrackingEvent::getId, event.getId())
                .set(TrackingEvent::getMileCode, mileCode)
                .set(TrackingEvent::getMilestoneInstanceId, milestoneInstanceId));
    }
}
