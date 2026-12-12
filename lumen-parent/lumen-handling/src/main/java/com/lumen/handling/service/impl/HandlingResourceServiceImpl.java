package com.lumen.handling.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.handling.HandlingErrorCode;
import com.lumen.handling.HandlingException;
import com.lumen.handling.dto.HandlingDtos;
import com.lumen.handling.entity.HandlingResource;
import com.lumen.handling.event.HandlingEvent;
import com.lumen.handling.mapper.HandlingResourceMapper;
import com.lumen.handling.service.HandlingResourceService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** 装卸资源服务实现：CAS 占用/释放防冲突. */
@Service
@RequiredArgsConstructor
public class HandlingResourceServiceImpl implements HandlingResourceService {
    private static final String IDLE = "IDLE";
    private static final String OCCUPIED = "OCCUPIED";

    private final HandlingResourceMapper mapper;
    private final EventBus eventBus;

    @Override
    @Transactional
    public HandlingDtos.ResourceView occupy(Long tenantId, HandlingDtos.OccupyRequest req) {
        if (req == null || req.resourceId() == null || req.occupiedBy() == null) {
            throw new HandlingException(HandlingErrorCode.PARAM_INVALID);
        }
        HandlingResource row = require(tenantId, req.resourceId());
        if (req.requestId() != null && req.occupiedBy().equals(row.getOccupiedBy())) {
            return toView(row); // 幂等：同一占用方重复请求
        }
        int n = mapper.update(null, new LambdaUpdateWrapper<HandlingResource>()
                .eq(HandlingResource::getId, row.getId())
                .eq(HandlingResource::getTenantId, tenantId)
                .eq(HandlingResource::getResStatus, IDLE)
                .set(HandlingResource::getResStatus, OCCUPIED)
                .set(HandlingResource::getOccupiedBy, req.occupiedBy()));
        if (n <= 0) {
            throw new HandlingException(HandlingErrorCode.RESOURCE_CONFLICT,
                    "resource=" + req.resourceId());
        }
        row.setResStatus(OCCUPIED);
        row.setOccupiedBy(req.occupiedBy());
        eventBus.publish(HandlingEvent.of(HandlingEvent.RESOURCE_OCCUPIED,
                tenantId, row.getId(), null, req.occupiedBy()));
        return toView(row);
    }

    @Override
    @Transactional
    public HandlingDtos.ResourceView release(Long tenantId, Long resourceId, String requestId) {
        HandlingResource row = require(tenantId, resourceId);
        int n = mapper.update(null, new LambdaUpdateWrapper<HandlingResource>()
                .eq(HandlingResource::getId, row.getId())
                .eq(HandlingResource::getTenantId, tenantId)
                .eq(HandlingResource::getResStatus, OCCUPIED)
                .set(HandlingResource::getResStatus, IDLE)
                .set(HandlingResource::getOccupiedBy, null));
        if (n <= 0) {
            throw new HandlingException(HandlingErrorCode.RESOURCE_CONFLICT, "未占用或已释放");
        }
        row.setResStatus(IDLE);
        row.setOccupiedBy(null);
        eventBus.publish(HandlingEvent.of(HandlingEvent.RESOURCE_RELEASED,
                tenantId, row.getId(), null, requestId));
        return toView(row);
    }

    @Override
    public List<HandlingDtos.ResourceView> availableByHub(Long tenantId, Long hubId) {
        return mapper.selectList(new LambdaQueryWrapper<HandlingResource>()
                .eq(HandlingResource::getTenantId, tenantId)
                .eq(hubId != null, HandlingResource::getTransitHubId, hubId)
                .eq(HandlingResource::getResStatus, IDLE)
                .orderByAsc(HandlingResource::getId))
                .stream().map(this::toView).toList();
    }

    @Override
    public HandlingDtos.ResourceView get(Long tenantId, Long resourceId) {
        return toView(require(tenantId, resourceId));
    }

    private HandlingResource require(Long tenantId, Long resourceId) {
        HandlingResource row = mapper.selectOne(new LambdaQueryWrapper<HandlingResource>()
                .eq(HandlingResource::getId, resourceId)
                .eq(HandlingResource::getTenantId, tenantId)
                .last("LIMIT 1"));
        if (row == null) throw new HandlingException(HandlingErrorCode.RESOURCE_NOT_FOUND);
        return row;
    }

    private HandlingDtos.ResourceView toView(HandlingResource r) {
        return new HandlingDtos.ResourceView(r.getId(), r.getResourceNo(), r.getResourceType(),
                r.getCapacity(), r.getTransitHubId(), r.getResStatus(), r.getOccupiedBy(), r.getRemark());
    }
}
