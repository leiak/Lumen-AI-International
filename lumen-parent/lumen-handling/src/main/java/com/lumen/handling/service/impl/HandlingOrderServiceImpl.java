package com.lumen.handling.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.handling.HandlingErrorCode;
import com.lumen.handling.HandlingException;
import com.lumen.handling.dto.HandlingDtos;
import com.lumen.handling.entity.HandlingOrder;
import com.lumen.handling.event.HandlingEvent;
import com.lumen.handling.mapper.HandlingOrderMapper;
import com.lumen.handling.service.HandlingOrderService;
import com.lumen.numbering.service.NumberGenerator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/** 装卸作业服务实现. */
@Service
@RequiredArgsConstructor
public class HandlingOrderServiceImpl implements HandlingOrderService {
    private static final String SM = "HD";
    private static final String SCHEDULED = "SCHEDULED";
    private static final Set<String> WORK_TYPES = Set.of("UNLOAD", "LOAD", "BOTH");

    private final HandlingOrderMapper mapper;
    private final NumberGenerator numberGenerator;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;

    @Override
    public HandlingDtos.OrderView create(Long tenantId, HandlingDtos.CreateOrderRequest req) {
        if (req == null || req.transshipmentTaskId() == null || req.workType() == null) {
            throw new HandlingException(HandlingErrorCode.PARAM_INVALID);
        }
        if (!WORK_TYPES.contains(req.workType())) {
            throw new HandlingException(HandlingErrorCode.PARAM_INVALID, req.workType());
        }
        HandlingOrder row = new HandlingOrder();
        row.setTenantId(tenantId);
        row.setHandlingNo(numberGenerator.generate("HDL"));
        row.setTransshipmentTaskId(req.transshipmentTaskId());
        row.setWorkType(req.workType());
        row.setResourceId(req.resourceId());
        row.setHandlerId(req.handlerId());
        row.setRemark(req.remark());
        row.setHdStatus(SCHEDULED);
        mapper.insert(row);
        return toView(row);
    }

    @Override
    @Transactional
    public HandlingDtos.OrderView start(Long tenantId, Long orderId) {
        return transition(tenantId, orderId, "start", "LOADING", HandlingEvent.HD_STARTED, "STARTED");
    }

    @Override
    @Transactional
    public HandlingDtos.OrderView complete(Long tenantId, Long orderId) {
        return transition(tenantId, orderId, "complete", "COMPLETED", HandlingEvent.HD_COMPLETED, "COMPLETED");
    }

    @Override
    @Transactional
    public HandlingDtos.OrderView exception(Long tenantId, Long orderId, String reason) {
        return transition(tenantId, orderId, "exc", "EXCEPTION", HandlingEvent.HD_EXC, reason);
    }

    @Override
    public List<HandlingDtos.OrderView> listByTask(Long tenantId, Long taskId) {
        return mapper.selectList(new LambdaQueryWrapper<HandlingOrder>()
                .eq(HandlingOrder::getTenantId, tenantId)
                .eq(HandlingOrder::getTransshipmentTaskId, taskId)
                .orderByAsc(HandlingOrder::getId))
                .stream().map(this::toView).toList();
    }

    @Override
    public List<HandlingDtos.OrderView> list(Long tenantId, String status, Long taskId) {
        String s = status == null || status.isBlank() ? null : status.trim();
        return mapper.selectList(new LambdaQueryWrapper<HandlingOrder>()
                        .eq(HandlingOrder::getTenantId, tenantId)
                        .eq(taskId != null, HandlingOrder::getTransshipmentTaskId, taskId)
                        .eq(s != null, HandlingOrder::getHdStatus, s)
                        .orderByDesc(HandlingOrder::getId))
                .stream().map(this::toView).toList();
    }

    private HandlingDtos.OrderView transition(Long tenantId, Long orderId, String action,
                                              String to, String eventType, String reason) {
        HandlingOrder row = require(tenantId, orderId);
        String from = row.getHdStatus();
        stateMachineEngine.assertTransition(SM, from, to);
        LambdaUpdateWrapper<HandlingOrder> wrapper = new LambdaUpdateWrapper<HandlingOrder>()
                .eq(HandlingOrder::getId, row.getId())
                .eq(HandlingOrder::getTenantId, tenantId)
                .eq(HandlingOrder::getHdStatus, from)
                .set(HandlingOrder::getHdStatus, to);
        if ("LOADING".equals(to)) wrapper.set(HandlingOrder::getStartedAt, LocalDateTime.now());
        if ("COMPLETED".equals(to)) wrapper.set(HandlingOrder::getCompletedAt, LocalDateTime.now());
        int n = mapper.update(null, wrapper);
        if (n <= 0) throw new HandlingException(HandlingErrorCode.STATE_TRANSITION_INVALID, "CAS 失败");
        row.setHdStatus(to);
        eventBus.publish(HandlingEvent.of(eventType, tenantId, row.getId(), null, reason));
        return toView(row);
    }

    private HandlingOrder require(Long tenantId, Long orderId) {
        HandlingOrder row = mapper.selectOne(new LambdaQueryWrapper<HandlingOrder>()
                .eq(HandlingOrder::getId, orderId)
                .eq(HandlingOrder::getTenantId, tenantId)
                .last("LIMIT 1"));
        if (row == null) throw new HandlingException(HandlingErrorCode.NOT_FOUND);
        return row;
    }

    private HandlingDtos.OrderView toView(HandlingOrder r) {
        return new HandlingDtos.OrderView(r.getId(), r.getHandlingNo(), r.getTransshipmentTaskId(),
                r.getWorkType(), r.getResourceId(), r.getHandlerId(), r.getHdStatus(),
                r.getStartedAt(), r.getCompletedAt(), r.getRemark());
    }
}
