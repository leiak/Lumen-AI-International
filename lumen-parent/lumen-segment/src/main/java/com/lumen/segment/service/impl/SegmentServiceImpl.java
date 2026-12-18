package com.lumen.segment.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.order.exception.OrderException;
import com.lumen.order.service.OrderService;
import com.lumen.segment.SegmentErrorCode;
import com.lumen.segment.SegmentException;
import com.lumen.segment.dto.SegmentDtos;
import com.lumen.segment.entity.OrderSegment;
import com.lumen.segment.event.SegmentEvent;
import com.lumen.segment.mapper.OrderSegmentMapper;
import com.lumen.segment.service.SegmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** 多式联运段服务实现. */
@Service
@RequiredArgsConstructor
public class SegmentServiceImpl implements SegmentService {
    private static final String SM = "SEGMENT";
    private static final String PENDING = "PENDING";
    private static final String CANCELLED = "CANCELLED";
    private static final Set<String> MODES = Set.of("SEA", "AIR", "RAIL", "LAND", "TRUCK", "WMS");

    private static final Map<String, String> ACTION_TO_STATE = Map.of(
            "pick", "PICKED",
            "depart", "IN_TRANSIT",
            "update", "IN_TRANSIT",
            "arrive", "ARRIVED",
            "deliver", "DELIVERED",
            "exception", "EXCEPTION",
            "resume", "IN_TRANSIT");
    private static final Map<String, String> ACTION_TO_EVENT = Map.of(
            "pick", SegmentEvent.PICKED,
            "depart", SegmentEvent.DEPARTED,
            "update", SegmentEvent.IN_TRANSIT,
            "arrive", SegmentEvent.ARRIVED,
            "deliver", SegmentEvent.DELIVERED,
            "exception", SegmentEvent.EXCEPTION,
            "resume", SegmentEvent.IN_TRANSIT);

    private final OrderSegmentMapper mapper;
    private final NumberGenerator numberGenerator;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;
    private final OrderService orderService;

    @Override
    @Transactional
    public SegmentDtos.View create(Long tenantId, SegmentDtos.CreateRequest req) {
        if (req == null || req.orderId() == null || req.segmentNo() == null
                || req.segmentMode() == null || req.requestId() == null) {
            throw new SegmentException(SegmentErrorCode.PARAM_INVALID);
        }
        if (!MODES.contains(req.segmentMode())) {
            throw new SegmentException(SegmentErrorCode.MODE_INVALID, req.segmentMode());
        }
        // request_id 幂等
        OrderSegment existing = mapper.selectOne(new LambdaQueryWrapper<OrderSegment>()
                .eq(OrderSegment::getTenantId, tenantId)
                .eq(OrderSegment::getRequestId, req.requestId())
                .last("LIMIT 1"));
        if (existing != null) return toView(existing);
        // 委托单存在性（只读）
        try {
            orderService.get(req.orderId());
        } catch (RuntimeException e) {
            throw new SegmentException(SegmentErrorCode.ORDER_NOT_FOUND,
                    "orderId=" + req.orderId());
        }
        // 段序号唯一
        Long dup = mapper.selectCount(new LambdaQueryWrapper<OrderSegment>()
                .eq(OrderSegment::getTenantId, tenantId)
                .eq(OrderSegment::getOrderId, req.orderId())
                .eq(OrderSegment::getSegmentNo, req.segmentNo()));
        if (dup != null && dup > 0) {
            throw new SegmentException(SegmentErrorCode.SEGMENT_NO_DUPLICATED);
        }

        OrderSegment row = new OrderSegment();
        row.setTenantId(tenantId);
        row.setOrderId(req.orderId());
        row.setSegmentNo(req.segmentNo());
        row.setSegmentNoLabel(numberGenerator.generate("SEG"));
        row.setSegmentMode(req.segmentMode());
        row.setOriginId(req.originId());
        row.setDestId(req.destId());
        row.setCarrierId(req.carrierId());
        row.setEtd(req.etd());
        row.setEta(req.eta());
        row.setRequestId(req.requestId());
        row.setRemark(req.remark());
        row.setSegmentStatus(PENDING);
        mapper.insert(row);
        publish(row, SegmentEvent.CREATED, "SEGMENT_CREATED");
        return toView(row);
    }

    @Override
    @Transactional
    public SegmentDtos.View advance(Long tenantId, Long segmentId, SegmentDtos.AdvanceRequest req) {
        if (req == null || req.action() == null) {
            throw new SegmentException(SegmentErrorCode.PARAM_INVALID);
        }
        String to = ACTION_TO_STATE.get(req.action());
        String eventType = ACTION_TO_EVENT.get(req.action());
        if (to == null || eventType == null) {
            throw new SegmentException(SegmentErrorCode.PARAM_INVALID, req.action());
        }
        OrderSegment row = require(tenantId, segmentId);
        String from = row.getSegmentStatus();
        stateMachineEngine.assertTransition(SM, from, to);
        requireUpdated(mapper.update(null, new LambdaUpdateWrapper<OrderSegment>()
                .eq(OrderSegment::getId, row.getId())
                .eq(OrderSegment::getTenantId, tenantId)
                .eq(OrderSegment::getSegmentStatus, from)
                .set(OrderSegment::getSegmentStatus, to)));
        row.setSegmentStatus(to);
        publish(row, eventType, req.reason());
        return toView(row);
    }

    @Override
    @Transactional
    public SegmentDtos.View cancel(Long tenantId, Long segmentId, String reason) {
        OrderSegment row = require(tenantId, segmentId);
        String from = row.getSegmentStatus();
        stateMachineEngine.assertTransition(SM, from, CANCELLED);
        requireUpdated(mapper.update(null, new LambdaUpdateWrapper<OrderSegment>()
                .eq(OrderSegment::getId, row.getId())
                .eq(OrderSegment::getTenantId, tenantId)
                .eq(OrderSegment::getSegmentStatus, from)
                .set(OrderSegment::getSegmentStatus, CANCELLED)));
        row.setSegmentStatus(CANCELLED);
        publish(row, SegmentEvent.CANCELLED, reason);
        return toView(row);
    }

    @Override
    public SegmentDtos.View get(Long tenantId, Long segmentId) {
        return toView(require(tenantId, segmentId));
    }

    @Override
    public List<SegmentDtos.View> listByOrder(Long tenantId, Long orderId) {
        return mapper.selectList(new LambdaQueryWrapper<OrderSegment>()
                .eq(OrderSegment::getTenantId, tenantId)
                .eq(OrderSegment::getOrderId, orderId)
                .orderByAsc(OrderSegment::getSegmentNo))
                .stream().map(this::toView).toList();
    }

    @Override
    public List<SegmentDtos.View> list(Long tenantId, String status, Long orderId, String mode) {
        String s = status == null || status.isBlank() ? null : status.trim();
        String m = mode == null || mode.isBlank() ? null : mode.trim();
        return mapper.selectList(new LambdaQueryWrapper<OrderSegment>()
                        .eq(OrderSegment::getTenantId, tenantId)
                        .eq(orderId != null, OrderSegment::getOrderId, orderId)
                        .eq(s != null, OrderSegment::getSegmentStatus, s)
                        .eq(m != null, OrderSegment::getSegmentMode, m)
                        .orderByDesc(OrderSegment::getId))
                .stream().map(this::toView).toList();
    }

    @Override
    public List<SegmentDtos.View> listOwned(Long tenantId, Long orderId, Long customerId) {
        if (customerId == null) throw new SegmentException(SegmentErrorCode.CUSTOMER_MISMATCH);
        // 校验委托单客户归属（跨客户拒绝）
        var order = orderService.getOwned(orderId, customerId);
        if (order == null) throw new SegmentException(SegmentErrorCode.CUSTOMER_MISMATCH);
        return listByOrder(tenantId, orderId);
    }

    @Override
    public SegmentDtos.View getOwned(Long tenantId, Long segmentId, Long customerId) {
        // 与 listOwned 同一口径：先取实体（不存在 → 404），再按委托单校验客户归属（跨客户 → 403）。
        // 校验失败时不返回任何段内容，避免泄露存在性以外的信息。
        SegmentDtos.View view = get(tenantId, segmentId);
        if (customerId == null) throw new SegmentException(SegmentErrorCode.CUSTOMER_MISMATCH);
        try {
            // getOwned 归属不符时抛 ORDER_NOT_FOUND（404，不泄露存在性），
            // 本域统一转成 CUSTOMER_MISMATCH（403），与 listOwned 的语义保持一致。
            orderService.getOwned(view.orderId(), customerId);
        } catch (OrderException e) {
            throw new SegmentException(SegmentErrorCode.CUSTOMER_MISMATCH);
        }
        return view;
    }

    private OrderSegment require(Long tenantId, Long segmentId) {
        OrderSegment row = mapper.selectOne(new LambdaQueryWrapper<OrderSegment>()
                .eq(OrderSegment::getId, segmentId)
                .eq(OrderSegment::getTenantId, tenantId)
                .last("LIMIT 1"));
        if (row == null) throw new SegmentException(SegmentErrorCode.NOT_FOUND);
        return row;
    }

    private void requireUpdated(int n) {
        if (n <= 0) throw new SegmentException(SegmentErrorCode.STATE_TRANSITION_INVALID, "CAS 失败");
    }

    private void publish(OrderSegment row, String eventType, String reason) {
        eventBus.publish(SegmentEvent.of(eventType, row.getTenantId(), row.getId(),
                row.getOrderId(), reason));
    }

    private SegmentDtos.View toView(OrderSegment r) {
        return new SegmentDtos.View(r.getId(), r.getSegmentNoLabel(), r.getOrderId(),
                r.getSegmentNo(), r.getSegmentMode(), r.getOriginId(), r.getDestId(),
                r.getCarrierId(), r.getEtd(), r.getEta(), r.getSegmentStatus(),
                r.getHandoverEventId(), r.getRequestId(), r.getRemark());
    }
}
