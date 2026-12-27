package com.lumen.reverse.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.reverse.ReverseErrorCode;
import com.lumen.reverse.ReverseException;
import com.lumen.reverse.dto.ReverseDtos;
import com.lumen.reverse.entity.ReturnRequest;
import com.lumen.reverse.event.ReverseEvent;
import com.lumen.reverse.mapper.ReturnRequestMapper;
import com.lumen.reverse.service.RefundPort;
import com.lumen.reverse.service.ReturnClosureService;
import com.lumen.reverse.service.ReturnRejectionPort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/** 退费与关单服务实现. */
@Service
@RequiredArgsConstructor
public class ReturnClosureServiceImpl implements ReturnClosureService {
    private static final String SM = "RETURN_REQUEST";

    private final ReturnRequestMapper mapper;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;
    private final RefundPort refundPort;
    private final ReturnRejectionPort rejectionPort;

    @Override
    @Transactional
    public ReverseDtos.RequestView refund(Long tenantId, Long requestId, BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new ReverseException(ReverseErrorCode.PARAM_INVALID, "退款金额必须为正");
        }
        ReturnRequest row = require(tenantId, requestId);
        BigDecimal value = row.getReceivedValue() != null
                ? row.getReceivedValue() : row.getReturnQty();
        if (value != null && amount.compareTo(value) > 0) {
            throw new ReverseException(ReverseErrorCode.AMOUNT_EXCEEDS_VALUE);
        }
        ReverseDtos.RequestView view = transition(tenantId, row, "refund", "REFUNDED",
                ReverseEvent.RV_REFUNDED, r -> {}, "refund:" + amount);
        refundPort.refund(tenantId, row.getId(), row.getOrderId(), amount);
        return view;
    }

    @Override
    @Transactional
    public ReverseDtos.RequestView close(Long tenantId, Long requestId) {
        ReturnRequest row = require(tenantId, requestId);
        return transition(tenantId, row, "close", "CLOSED",
                ReverseEvent.RV_CLOSED, r -> {}, "closed");
    }

    @Override
    @Transactional
    public void onReject(Long tenantId, Long requestId, String reason) {
        ReturnRequest row = require(tenantId, requestId);
        String status = row.getRequestStatus();
        if ("CLOSED".equals(status) || "REJECTED".equals(status)) {
            throw new ReverseException(ReverseErrorCode.STATE_TRANSITION_INVALID,
                    "已关单/已驳回申请不可拒签退运: " + status);
        }
        if (row.getOrderId() == null) {
            throw new ReverseException(ReverseErrorCode.PARAM_INVALID, "退货申请未关联委托单");
        }
        rejectionPort.triggerReturnShipment(tenantId, row.getId(), row.getOrderId(), reason);
    }

    private ReturnRequest require(Long tenantId, Long requestId) {
        ReturnRequest row = mapper.selectOne(new LambdaQueryWrapper<ReturnRequest>()
                .eq(ReturnRequest::getTenantId, tenantId)
                .eq(ReturnRequest::getId, requestId)
                .last("LIMIT 1"));
        if (row == null) throw new ReverseException(ReverseErrorCode.REQUEST_NOT_FOUND);
        return row;
    }

    private ReverseDtos.RequestView transition(Long tenantId, ReturnRequest row, String action,
                                               String to, String eventType,
                                               java.util.function.Consumer<ReturnRequest> mutator,
                                               String reason) {
        String from = row.getRequestStatus();
        stateMachineEngine.assertTransition(SM, from, to);
        mutator.accept(row);
        row.setRequestStatus(to);
        int updated = mapper.update(row, new LambdaUpdateWrapper<ReturnRequest>()
                .eq(ReturnRequest::getId, row.getId())
                .eq(ReturnRequest::getTenantId, tenantId)
                .eq(ReturnRequest::getRequestStatus, from));
        if (updated == 0) throw new ReverseException(ReverseErrorCode.STATE_TRANSITION_INVALID, "并发冲突");
        eventBus.publish(ReverseEvent.of(eventType, tenantId, row.getId(), row.getOrderId(), reason));
        return new ReverseDtos.RequestView(row.getId(), row.getReturnNo(), row.getRequestId(),
                row.getCustomerId(), row.getOrderId(), row.getReturnType(), row.getReason(),
                row.getReturnQty(), row.getRequestStatus(), row.getApproverId(),
                row.getReturnOrderId(), row.getDecisionAt());
    }
}
