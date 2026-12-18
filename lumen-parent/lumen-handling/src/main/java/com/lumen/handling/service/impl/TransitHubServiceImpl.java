package com.lumen.handling.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.handling.HandlingErrorCode;
import com.lumen.handling.HandlingException;
import com.lumen.handling.dto.HandlingDtos;
import com.lumen.handling.entity.HandlingResource;
import com.lumen.handling.entity.TransitHub;
import com.lumen.handling.entity.TransshipmentTask;
import com.lumen.handling.mapper.HandlingResourceMapper;
import com.lumen.handling.mapper.TransitHubMapper;
import com.lumen.handling.mapper.TransshipmentTaskMapper;
import com.lumen.handling.service.TransitHubService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** 中转节点服务实现（4.42 补 create/update/delete）。 */
@Service
@RequiredArgsConstructor
public class TransitHubServiceImpl implements TransitHubService {
    private final TransitHubMapper mapper;
    private final HandlingResourceMapper resourceMapper;
    private final TransshipmentTaskMapper taskMapper;

    @Override
    public List<HandlingDtos.HubView> list(Long tenantId) {
        return mapper.selectList(new LambdaQueryWrapper<TransitHub>()
                .eq(TransitHub::getTenantId, tenantId)
                .orderByAsc(TransitHub::getId))
                .stream().map(this::toView).toList();
    }

    @Override
    public List<HandlingDtos.HubView> available(Long tenantId) {
        return mapper.selectList(new LambdaQueryWrapper<TransitHub>()
                .eq(TransitHub::getTenantId, tenantId)
                .eq(TransitHub::getHubStatus, "NORMAL")
                .orderByAsc(TransitHub::getId))
                .stream().map(this::toView).toList();
    }

    @Override
    public HandlingDtos.HubView get(Long tenantId, Long hubId) {
        return toView(require(tenantId, hubId));
    }

    @Override
    @Transactional
    public HandlingDtos.HubView create(Long tenantId, HandlingDtos.HubUpsertRequest req) {
        if (req == null || blank(req.hubNo()) || blank(req.hubName())) {
            throw new HandlingException(HandlingErrorCode.PARAM_INVALID, "hubNo/hubName 必填");
        }
        String hubNo = req.hubNo().trim();
        Long duplicate = mapper.selectCount(new LambdaQueryWrapper<TransitHub>()
                .eq(TransitHub::getTenantId, tenantId)
                .eq(TransitHub::getHubNo, hubNo));
        if (duplicate != null && duplicate > 0) {
            throw new HandlingException(HandlingErrorCode.DUPLICATE_NO, "hubNo=" + hubNo);
        }
        TransitHub row = new TransitHub();
        row.setTenantId(tenantId);
        row.setHubNo(hubNo);
        row.setHubName(req.hubName().trim());
        row.setHubType(blank(req.hubType()) ? "YARD" : req.hubType());
        row.setCountry(req.country());
        row.setRegion(req.region());
        row.setAddress(req.address());
        row.setCapacity(req.capacity());
        row.setHubStatus(blank(req.hubStatus()) ? "NORMAL" : req.hubStatus());
        mapper.insert(row);
        return toView(row);
    }

    @Override
    @Transactional
    public HandlingDtos.HubView update(Long tenantId, Long hubId, HandlingDtos.HubUpsertRequest req) {
        TransitHub row = require(tenantId, hubId);
        if (req != null) {
            if (!blank(req.hubName())) row.setHubName(req.hubName().trim());
            if (!blank(req.hubType())) row.setHubType(req.hubType());
            if (req.country() != null) row.setCountry(req.country());
            if (req.region() != null) row.setRegion(req.region());
            if (req.address() != null) row.setAddress(req.address());
            if (req.capacity() != null) row.setCapacity(req.capacity());
            if (!blank(req.hubStatus())) row.setHubStatus(req.hubStatus());
        }
        if (mapper.updateById(row) == 0) {
            throw new HandlingException(HandlingErrorCode.PARAM_INVALID, "枢纽并发更新冲突");
        }
        return toView(row);
    }

    @Override
    @Transactional
    public void delete(Long tenantId, Long hubId) {
        require(tenantId, hubId);
        Long resources = resourceMapper.selectCount(new LambdaQueryWrapper<HandlingResource>()
                .eq(HandlingResource::getTenantId, tenantId)
                .eq(HandlingResource::getTransitHubId, hubId));
        if (resources != null && resources > 0) {
            throw new HandlingException(HandlingErrorCode.HUB_IN_USE, "关联资源数=" + resources);
        }
        Long tasks = taskMapper.selectCount(new LambdaQueryWrapper<TransshipmentTask>()
                .eq(TransshipmentTask::getTenantId, tenantId)
                .eq(TransshipmentTask::getTransitHubId, hubId));
        if (tasks != null && tasks > 0) {
            throw new HandlingException(HandlingErrorCode.HUB_IN_USE, "关联任务数=" + tasks);
        }
        mapper.deleteById(hubId);
    }

    private TransitHub require(Long tenantId, Long hubId) {
        TransitHub row = mapper.selectOne(new LambdaQueryWrapper<TransitHub>()
                .eq(TransitHub::getId, hubId)
                .eq(TransitHub::getTenantId, tenantId)
                .last("LIMIT 1"));
        if (row == null) throw new HandlingException(HandlingErrorCode.HUB_NOT_FOUND);
        return row;
    }

    private HandlingDtos.HubView toView(TransitHub h) {
        return new HandlingDtos.HubView(h.getId(), h.getHubNo(), h.getHubName(), h.getHubType(),
                h.getCountry(), h.getRegion(), h.getAddress(), h.getCapacity(), h.getHubStatus());
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
