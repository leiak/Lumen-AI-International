package com.lumen.segment.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.segment.SegmentErrorCode;
import com.lumen.segment.SegmentException;
import com.lumen.segment.dto.SegmentDtos;
import com.lumen.segment.entity.OrderSegment;
import com.lumen.segment.entity.SegmentHandover;
import com.lumen.segment.event.SegmentEvent;
import com.lumen.segment.mapper.OrderSegmentMapper;
import com.lumen.segment.mapper.SegmentHandoverMapper;
import com.lumen.segment.service.HandoverService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** 段间交接服务实现. */
@Service
@RequiredArgsConstructor
public class HandoverServiceImpl implements HandoverService {
    private static final Set<String> TYPES = Set.of("ARRIVED", "LOADING", "TRANSFERRED", "DEPARTED");
    private static final Map<String, String> TYPE_TO_EVENT = Map.of(
            "ARRIVED", SegmentEvent.HANDOVER_ARRIVED,
            "LOADING", SegmentEvent.HANDOVER_LOADING,
            "TRANSFERRED", SegmentEvent.HANDOVER_TRANSFERRED,
            "DEPARTED", SegmentEvent.HANDOVER_DEPARTED);

    private final SegmentHandoverMapper handoverMapper;
    private final OrderSegmentMapper segmentMapper;
    private final EventBus eventBus;

    @Override
    @Transactional
    public SegmentDtos.HandoverView record(Long tenantId, SegmentDtos.HandoverRequest req) {
        if (req == null || req.orderId() == null || req.handoverType() == null
                || req.requestId() == null) {
            throw new SegmentException(SegmentErrorCode.PARAM_INVALID);
        }
        if (!TYPES.contains(req.handoverType())) {
            throw new SegmentException(SegmentErrorCode.HANDOVER_TYPE_INVALID, req.handoverType());
        }
        // request_id 幂等
        SegmentHandover existing = handoverMapper.selectOne(new LambdaQueryWrapper<SegmentHandover>()
                .eq(SegmentHandover::getTenantId, tenantId)
                .eq(SegmentHandover::getRequestId, req.requestId())
                .last("LIMIT 1"));
        if (existing != null) return toView(existing);

        // 段归属校验：前后段都必须属于同一委托单
        validateSegment(tenantId, req.fromSegmentId(), req.orderId());
        validateSegment(tenantId, req.toSegmentId(), req.orderId());

        SegmentHandover row = new SegmentHandover();
        row.setTenantId(tenantId);
        row.setOrderId(req.orderId());
        row.setFromSegmentId(req.fromSegmentId());
        row.setToSegmentId(req.toSegmentId());
        row.setHandoverType(req.handoverType());
        row.setEventTime(req.eventTime());
        row.setLocation(req.location());
        row.setQuantity(req.quantity());
        row.setDocNo(req.docNo());
        row.setExceptionFlag(req.exceptionFlag() == null ? 0 : req.exceptionFlag());
        row.setResponsibilityParty(req.responsibilityParty());
        row.setRequestId(req.requestId());
        row.setRemark(req.remark());
        handoverMapper.insert(row);

        // 回填前后段的 handover_event_id（CAS 不依赖状态）
        if (req.fromSegmentId() != null) {
            segmentMapper.update(null, new LambdaUpdateWrapper<OrderSegment>()
                    .eq(OrderSegment::getId, req.fromSegmentId())
                    .eq(OrderSegment::getTenantId, tenantId)
                    .set(OrderSegment::getHandoverEventId, row.getId()));
        }
        if (req.toSegmentId() != null) {
            segmentMapper.update(null, new LambdaUpdateWrapper<OrderSegment>()
                    .eq(OrderSegment::getId, req.toSegmentId())
                    .eq(OrderSegment::getTenantId, tenantId)
                    .set(OrderSegment::getHandoverEventId, row.getId()));
        }

        eventBus.publish(SegmentEvent.of(TYPE_TO_EVENT.get(req.handoverType()),
                tenantId, row.getId(), req.orderId(),
                req.exceptionFlag() != null && req.exceptionFlag() == 1 ? "HANDOVER_EXCEPTION" : "HANDOVER_OK"));
        return toView(row);
    }

    @Override
    public List<SegmentDtos.HandoverView> listByOrder(Long tenantId, Long orderId) {
        return handoverMapper.selectList(new LambdaQueryWrapper<SegmentHandover>()
                .eq(SegmentHandover::getTenantId, tenantId)
                .eq(SegmentHandover::getOrderId, orderId)
                .orderByAsc(SegmentHandover::getId))
                .stream().map(this::toView).toList();
    }

    @Override
    public SegmentDtos.HandoverView get(Long tenantId, Long handoverId) {
        SegmentHandover row = handoverMapper.selectOne(new LambdaQueryWrapper<SegmentHandover>()
                .eq(SegmentHandover::getId, handoverId)
                .eq(SegmentHandover::getTenantId, tenantId)
                .last("LIMIT 1"));
        if (row == null) throw new SegmentException(SegmentErrorCode.NOT_FOUND);
        return toView(row);
    }

    private void validateSegment(Long tenantId, Long segmentId, Long orderId) {
        if (segmentId == null) return;
        OrderSegment seg = segmentMapper.selectOne(new LambdaQueryWrapper<OrderSegment>()
                .eq(OrderSegment::getId, segmentId)
                .eq(OrderSegment::getTenantId, tenantId)
                .last("LIMIT 1"));
        if (seg == null || !seg.getOrderId().equals(orderId)) {
            throw new SegmentException(SegmentErrorCode.HANDOVER_SEGMENT_INVALID);
        }
    }

    private SegmentDtos.HandoverView toView(SegmentHandover r) {
        return new SegmentDtos.HandoverView(r.getId(), r.getOrderId(), r.getFromSegmentId(),
                r.getToSegmentId(), r.getHandoverType(), r.getEventTime(), r.getLocation(),
                r.getQuantity(), r.getDocNo(), r.getExceptionFlag(), r.getResponsibilityParty(),
                r.getRequestId(), r.getRemark());
    }
}
