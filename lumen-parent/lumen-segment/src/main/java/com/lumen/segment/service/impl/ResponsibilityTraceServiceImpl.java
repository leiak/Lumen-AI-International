package com.lumen.segment.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.segment.SegmentErrorCode;
import com.lumen.segment.SegmentException;
import com.lumen.segment.dto.SegmentDtos;
import com.lumen.segment.entity.OrderSegment;
import com.lumen.segment.entity.SegmentHandover;
import com.lumen.segment.mapper.OrderSegmentMapper;
import com.lumen.segment.mapper.SegmentHandoverMapper;
import com.lumen.segment.service.ResponsibilityTraceService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/** 责任回溯实现：沿前段→交接责任方→后段组装责任链，只读. */
@Service
@RequiredArgsConstructor
public class ResponsibilityTraceServiceImpl implements ResponsibilityTraceService {
    private final SegmentHandoverMapper handoverMapper;
    private final OrderSegmentMapper segmentMapper;

    @Override
    public SegmentDtos.TraceView trace(Long tenantId, Long handoverId) {
        SegmentHandover h = handoverMapper.selectOne(new LambdaQueryWrapper<SegmentHandover>()
                .eq(SegmentHandover::getId, handoverId)
                .eq(SegmentHandover::getTenantId, tenantId)
                .last("LIMIT 1"));
        if (h == null) throw new SegmentException(SegmentErrorCode.NOT_FOUND);

        List<String> chain = new ArrayList<>();
        String fromParty = carrierOf(tenantId, h.getFromSegmentId());
        String toParty = carrierOf(tenantId, h.getToSegmentId());
        if (fromParty != null) chain.add("FROM_SEGMENT:" + fromParty);
        if (h.getResponsibilityParty() != null) chain.add("HANDOVER:" + h.getResponsibilityParty());
        if (toParty != null) chain.add("TO_SEGMENT:" + toParty);

        return new SegmentDtos.TraceView(h.getId(), h.getOrderId(), h.getFromSegmentId(),
                h.getToSegmentId(), h.getResponsibilityParty(), chain);
    }

    private String carrierOf(Long tenantId, Long segmentId) {
        if (segmentId == null) return null;
        OrderSegment seg = segmentMapper.selectOne(new LambdaQueryWrapper<OrderSegment>()
                .eq(OrderSegment::getId, segmentId)
                .eq(OrderSegment::getTenantId, tenantId)
                .last("LIMIT 1"));
        return seg == null ? null : String.valueOf(seg.getCarrierId());
    }
}
