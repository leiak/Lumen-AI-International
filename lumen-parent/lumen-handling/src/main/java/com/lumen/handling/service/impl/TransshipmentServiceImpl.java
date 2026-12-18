package com.lumen.handling.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.handling.HandlingErrorCode;
import com.lumen.handling.HandlingException;
import com.lumen.handling.dto.HandlingDtos;
import com.lumen.handling.entity.TransshipmentTask;
import com.lumen.handling.event.HandlingEvent;
import com.lumen.handling.mapper.TransshipmentTaskMapper;
import com.lumen.handling.service.SegmentHandoverPort;
import com.lumen.handling.service.TransshipmentService;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.order.exception.OrderException;
import com.lumen.order.service.OrderService;
import com.lumen.segment.entity.OrderSegment;
import com.lumen.segment.mapper.OrderSegmentMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 转运任务服务实现. */
@Service
@RequiredArgsConstructor
public class TransshipmentServiceImpl implements TransshipmentService {
    private static final String SM = "TS";
    private static final String PENDING = "PENDING";
    private static final Set<String> MODES = Set.of("CHANGE_OVER", "DIRECT", "STORE");
    private static final Map<String, String> ACTION_TO_STATE = Map.of(
            "arrive", "ARRIVED", "load", "LOADING", "transfer", "TRANSFERRED",
            "depart", "DEPARTED", "exception", "EXCEPTION");
    private static final Map<String, String> ACTION_TO_EVENT = Map.of(
            "arrive", HandlingEvent.TS_ARRIVED, "load", HandlingEvent.TS_LOADING,
            "transfer", HandlingEvent.TS_TRANSFERRED, "depart", HandlingEvent.TS_DEPARTED,
            "exception", HandlingEvent.TS_EXCEPTION);

    private final TransshipmentTaskMapper mapper;
    private final OrderSegmentMapper segmentMapper;
    private final NumberGenerator numberGenerator;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;
    private final OrderService orderService;
    private final SegmentHandoverPort segmentHandoverPort;

    @Override
    @Transactional
    public HandlingDtos.TaskView create(Long tenantId, HandlingDtos.CreateTaskRequest req) {
        if (req == null || req.orderId() == null || req.tsMode() == null || req.requestId() == null) {
            throw new HandlingException(HandlingErrorCode.PARAM_INVALID);
        }
        if (!MODES.contains(req.tsMode())) {
            throw new HandlingException(HandlingErrorCode.PARAM_INVALID, "ts_mode=" + req.tsMode());
        }
        TransshipmentTask existing = mapper.selectOne(new LambdaQueryWrapper<TransshipmentTask>()
                .eq(TransshipmentTask::getTenantId, tenantId)
                .eq(TransshipmentTask::getRequestId, req.requestId())
                .last("LIMIT 1"));
        if (existing != null) return toView(existing);

        try {
            orderService.get(req.orderId());
        } catch (RuntimeException e) {
            throw new HandlingException(HandlingErrorCode.ORDER_NOT_FOUND);
        }
        validateSegment(tenantId, req.fromSegmentId(), req.orderId());
        validateSegment(tenantId, req.toSegmentId(), req.orderId());

        TransshipmentTask row = new TransshipmentTask();
        row.setTenantId(tenantId);
        row.setTaskNo(numberGenerator.generate("TSK"));
        row.setOrderId(req.orderId());
        row.setFromSegmentId(req.fromSegmentId());
        row.setToSegmentId(req.toSegmentId());
        row.setTransitHubId(req.transitHubId());
        row.setTsMode(req.tsMode());
        row.setPlannedAt(req.plannedAt());
        row.setRequestId(req.requestId());
        row.setRemark(req.remark());
        row.setTsStatus(PENDING);
        mapper.insert(row);
        return toView(row);
    }

    @Override
    @Transactional
    public HandlingDtos.TaskView advance(Long tenantId, Long taskId, HandlingDtos.AdvanceRequest req) {
        if (req == null || req.action() == null) {
            throw new HandlingException(HandlingErrorCode.PARAM_INVALID);
        }
        String to = ACTION_TO_STATE.get(req.action());
        String eventType = ACTION_TO_EVENT.get(req.action());
        if (to == null || eventType == null) {
            throw new HandlingException(HandlingErrorCode.PARAM_INVALID, req.action());
        }
        TransshipmentTask row = require(tenantId, taskId);
        String from = row.getTsStatus();
        stateMachineEngine.assertTransition(SM, from, to);
        requireUpdated(mapper.update(null, new LambdaUpdateWrapper<TransshipmentTask>()
                .eq(TransshipmentTask::getId, row.getId())
                .eq(TransshipmentTask::getTenantId, tenantId)
                .eq(TransshipmentTask::getTsStatus, from)
                .set(TransshipmentTask::getTsStatus, to)
                .set(TransshipmentTask::getActualAt, LocalDateTime.now())));
        row.setTsStatus(to);
        eventBus.publish(HandlingEvent.of(eventType, tenantId, row.getId(), row.getOrderId(), req.reason()));
        // 换装完成回调段交接端口（只回调，不重复注册 segment.handover.* 事件键）
        if ("transfer".equals(req.action())) {
            segmentHandoverPort.onTransferred(tenantId, row.getOrderId(),
                    row.getFromSegmentId(), row.getToSegmentId(), req.requestId());
        }
        return toView(row);
    }

    @Override
    public HandlingDtos.TaskView get(Long tenantId, Long taskId) {
        return toView(require(tenantId, taskId));
    }

    @Override
    public List<HandlingDtos.TaskView> listByOrder(Long tenantId, Long orderId) {
        return mapper.selectList(new LambdaQueryWrapper<TransshipmentTask>()
                .eq(TransshipmentTask::getTenantId, tenantId)
                .eq(TransshipmentTask::getOrderId, orderId)
                .orderByAsc(TransshipmentTask::getId))
                .stream().map(this::toView).toList();
    }

    @Override
    public List<HandlingDtos.TaskView> list(Long tenantId, String status, Long orderId) {
        String s = status == null || status.isBlank() ? null : status.trim();
        return mapper.selectList(new LambdaQueryWrapper<TransshipmentTask>()
                        .eq(TransshipmentTask::getTenantId, tenantId)
                        .eq(orderId != null, TransshipmentTask::getOrderId, orderId)
                        .eq(s != null, TransshipmentTask::getTsStatus, s)
                        .orderByDesc(TransshipmentTask::getId))
                .stream().map(this::toView).toList();
    }

    @Override
    public List<HandlingDtos.TaskView> listOwned(Long tenantId, Long orderId, Long customerId) {
        if (customerId == null) throw new HandlingException(HandlingErrorCode.CUSTOMER_MISMATCH);
        if (orderService.getOwned(orderId, customerId) == null) {
            throw new HandlingException(HandlingErrorCode.CUSTOMER_MISMATCH);
        }
        return listByOrder(tenantId, orderId);
    }

    @Override
    public HandlingDtos.TaskView getOwned(Long tenantId, Long taskId, Long customerId) {
        // 与 listOwned 同一口径：先取实体（不存在 → 404），再按委托单校验客户归属（跨客户 → 403）。
        HandlingDtos.TaskView view = get(tenantId, taskId);
        if (customerId == null) throw new HandlingException(HandlingErrorCode.CUSTOMER_MISMATCH);
        try {
            orderService.getOwned(view.orderId(), customerId);
        } catch (OrderException e) {
            throw new HandlingException(HandlingErrorCode.CUSTOMER_MISMATCH);
        }
        return view;
    }

    private void validateSegment(Long tenantId, Long segmentId, Long orderId) {
        if (segmentId == null) return;
        OrderSegment seg = segmentMapper.selectOne(new LambdaQueryWrapper<OrderSegment>()
                .eq(OrderSegment::getId, segmentId)
                .eq(OrderSegment::getTenantId, tenantId)
                .last("LIMIT 1"));
        if (seg == null || !seg.getOrderId().equals(orderId)) {
            throw new HandlingException(HandlingErrorCode.SEGMENT_NOT_FOUND);
        }
    }

    private TransshipmentTask require(Long tenantId, Long taskId) {
        TransshipmentTask row = mapper.selectOne(new LambdaQueryWrapper<TransshipmentTask>()
                .eq(TransshipmentTask::getId, taskId)
                .eq(TransshipmentTask::getTenantId, tenantId)
                .last("LIMIT 1"));
        if (row == null) throw new HandlingException(HandlingErrorCode.NOT_FOUND);
        return row;
    }

    private void requireUpdated(int n) {
        if (n <= 0) throw new HandlingException(HandlingErrorCode.STATE_TRANSITION_INVALID, "CAS 失败");
    }

    private HandlingDtos.TaskView toView(TransshipmentTask r) {
        return new HandlingDtos.TaskView(r.getId(), r.getTaskNo(), r.getOrderId(),
                r.getFromSegmentId(), r.getToSegmentId(), r.getTransitHubId(), r.getTsMode(),
                r.getTsStatus(), r.getResourceId(), r.getPlannedAt(), r.getActualAt(),
                r.getRequestId(), r.getRemark());
    }
}
