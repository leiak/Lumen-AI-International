package com.lumen.handling.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.handling.HandlingErrorCode;
import com.lumen.handling.HandlingException;
import com.lumen.handling.dto.HandlingDtos;
import com.lumen.handling.entity.TransitHub;
import com.lumen.handling.mapper.TransitHubMapper;
import com.lumen.handling.service.TransitHubService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/** 中转节点服务实现. */
@Service
@RequiredArgsConstructor
public class TransitHubServiceImpl implements TransitHubService {
    private final TransitHubMapper mapper;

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
        TransitHub row = mapper.selectOne(new LambdaQueryWrapper<TransitHub>()
                .eq(TransitHub::getId, hubId)
                .eq(TransitHub::getTenantId, tenantId)
                .last("LIMIT 1"));
        if (row == null) throw new HandlingException(HandlingErrorCode.HUB_NOT_FOUND);
        return toView(row);
    }

    private HandlingDtos.HubView toView(TransitHub h) {
        return new HandlingDtos.HubView(h.getId(), h.getHubNo(), h.getHubName(), h.getHubType(),
                h.getCountry(), h.getRegion(), h.getAddress(), h.getCapacity(), h.getHubStatus());
    }
}
