package com.lumen.reverse.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.order.service.OrderService;
import com.lumen.reverse.ReverseErrorCode;
import com.lumen.reverse.ReverseException;
import com.lumen.reverse.dto.ReverseDtos;
import com.lumen.reverse.entity.ReturnRequest;
import com.lumen.reverse.event.ReverseEvent;
import com.lumen.reverse.mapper.ReturnRequestMapper;
import com.lumen.reverse.service.ReturnApprovalPolicy;
import com.lumen.reverse.service.ReturnRequestService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** 退货申请服务实现. */
@Service
@RequiredArgsConstructor
public class ReturnRequestServiceImpl implements ReturnRequestService {
    private static final String SM = "RETURN_REQUEST";
    private static final String DRAFT = "DRAFT";
    private static final Set<String> TYPES = Set.of(
            "NO_REASON_7D", "QUALITY", "WRONG_SHIP", "EXCHANGE", "REJECT");

    private final ReturnRequestMapper mapper;
    private final NumberGenerator numberGenerator;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;
    private final OrderService orderService;
    private final ReturnApprovalPolicy approvalPolicy;

    @Override
    @Transactional
    public ReverseDtos.RequestView create(Long tenantId, ReverseDtos.CreateRequest req) {
        if (req == null || req.customerId() == null || req.returnType() == null
                || req.requestId() == null || req.requestId().isBlank()) {
            throw new ReverseException(ReverseErrorCode.PARAM_INVALID);
        }
        if (!TYPES.contains(req.returnType())) {
            throw new ReverseException(ReverseErrorCode.RETURN_TYPE_INVALID, "returnType=" + req.returnType());
        }
        ReturnRequest existing = mapper.selectOne(new LambdaQueryWrapper<ReturnRequest>()
                .eq(ReturnRequest::getTenantId, tenantId)
                .eq(ReturnRequest::getRequestId, req.requestId())
                .last("LIMIT 1"));
        if (existing != null) return toView(existing);

        if (req.orderId() != null) {
            try {
                orderService.get(req.orderId());
            } catch (RuntimeException e) {
                throw new ReverseException(ReverseErrorCode.ORDER_NOT_FOUND);
            }
        }

        ReturnRequest row = new ReturnRequest();
        row.setTenantId(tenantId);
        row.setReturnNo(numberGenerator.generate("RTN"));
        row.setRequestId(req.requestId());
        row.setCustomerId(req.customerId());
        row.setOrderId(req.orderId());
        row.setReturnType(req.returnType());
        row.setReason(req.reason());
        row.setReasonCode(req.reasonCode());
        row.setReturnQty(req.returnQty());
        row.setRequestStatus(DRAFT);
        mapper.insert(row);
        return toView(row);
    }

    @Override
    @Transactional
    public ReverseDtos.RequestView submit(Long tenantId, Long requestId) {
        return transition(tenantId, requestId, "submit", "PENDING_APPROVAL",
                ReverseEvent.RV_REQUESTED, row -> {}, null);
    }

    @Override
    @Transactional
    public ReverseDtos.RequestView approve(Long tenantId, Long requestId, ReverseDtos.DecisionRequest decision) {
        if (decision == null || decision.approverId() == null) {
            throw new ReverseException(ReverseErrorCode.APPROVAL_REQUIRED);
        }
        ReturnRequest row = require(tenantId, requestId);
        boolean creditOk = true; // 默认信用通过，真实信用由租户规则覆盖（EP-R1）
        boolean withinWindow = true; // 默认时限窗口内，真实时限由租户规则覆盖
        if (!approvalPolicy.approve(row.getReason(), row.getReturnType(), creditOk, withinWindow)) {
            throw new ReverseException(ReverseErrorCode.APPROVAL_REJECTED, "审批规则未通过");
        }
        return transition(tenantId, requestId, "approve", "APPROVED",
                ReverseEvent.RV_APPROVED, r -> {
                    r.setApproverId(decision.approverId());
                    r.setDecisionAt(LocalDateTime.now());
                }, decision.reason());
    }

    @Override
    @Transactional
    public ReverseDtos.RequestView reject(Long tenantId, Long requestId, ReverseDtos.DecisionRequest decision) {
        if (decision == null || decision.approverId() == null
                || decision.reason() == null || decision.reason().isBlank()) {
            throw new ReverseException(ReverseErrorCode.APPROVAL_REQUIRED, "驳回原因必填");
        }
        ReverseDtos.RequestView result = transition(tenantId, requestId, "reject", "REJECTED",
                ReverseEvent.RV_REJECTED, r -> {
                    r.setApproverId(decision.approverId());
                    r.setDecisionAt(LocalDateTime.now());
                }, decision.reason());
        // 拒签退货类型经端口触发退运，不重发 tracking 已占用的异常事件键
        return result;
    }

    @Override
    @Transactional
    public ReverseDtos.RequestView dispatch(Long tenantId, Long requestId) {
        return transition(tenantId, requestId, "dispatch", "EXECUTING",
                ReverseEvent.RV_EXECUTING, row -> {}, null);
    }

    @Override
    @Transactional
    public ReverseDtos.RequestView markReceived(Long tenantId, Long requestId) {
        return transition(tenantId, requestId, "receive", "RECEIVED",
                ReverseEvent.RV_RECEIVED, row -> {}, null);
    }

    @Override
    @Transactional
    public ReverseDtos.RequestView markInspecting(Long tenantId, Long requestId) {
        return transition(tenantId, requestId, "inspect", "INSPECTING",
                ReverseEvent.RV_INSPECTING, row -> {}, null);
    }

    @Override
    @Transactional
    public ReverseDtos.RequestView markProcessed(Long tenantId, Long requestId) {
        return transition(tenantId, requestId, "process", "PROCESSED",
                ReverseEvent.RV_PROCESSED, row -> {}, null);
    }

    @Override
    public ReverseDtos.RequestView getOwned(Long tenantId, Long requestId, Long customerId) {
        ReturnRequest row = require(tenantId, requestId);
        if (!java.util.Objects.equals(row.getCustomerId(), customerId)) {
            throw new ReverseException(ReverseErrorCode.CUSTOMER_MISMATCH);
        }
        return toView(row);
    }

    @Override
    public ReverseDtos.RequestView get(Long tenantId, Long requestId) {
        return toView(require(tenantId, requestId));
    }

    @Override
    public List<ReverseDtos.RequestView> listByCustomer(Long tenantId, Long customerId) {
        return mapper.selectList(new LambdaQueryWrapper<ReturnRequest>()
                .eq(ReturnRequest::getTenantId, tenantId)
                .eq(ReturnRequest::getCustomerId, customerId)
                .orderByDesc(ReturnRequest::getId))
                .stream().map(this::toView).toList();
    }

    @Override
    public List<ReverseDtos.RequestView> list(Long tenantId, String status, Long customerId) {
        String s = status == null || status.isBlank() ? null : status.trim();
        return mapper.selectList(new LambdaQueryWrapper<ReturnRequest>()
                        .eq(ReturnRequest::getTenantId, tenantId)
                        .eq(customerId != null, ReturnRequest::getCustomerId, customerId)
                        .eq(s != null, ReturnRequest::getRequestStatus, s)
                        .orderByDesc(ReturnRequest::getId))
                .stream().map(this::toView).toList();
    }

    private ReturnRequest require(Long tenantId, Long requestId) {
        ReturnRequest row = mapper.selectOne(new LambdaQueryWrapper<ReturnRequest>()
                .eq(ReturnRequest::getTenantId, tenantId)
                .eq(ReturnRequest::getId, requestId)
                .last("LIMIT 1"));
        if (row == null) throw new ReverseException(ReverseErrorCode.REQUEST_NOT_FOUND);
        return row;
    }

    private ReverseDtos.RequestView transition(Long tenantId, Long requestId, String action,
                                               String to, String eventType,
                                               Consumer<ReturnRequest> mutator, String reason) {
        ReturnRequest row = require(tenantId, requestId);
        String from = row.getRequestStatus();
        stateMachineEngine.assertTransition(SM, from, to);
        mutator.accept(row);
        row.setRequestStatus(to);
        int updated = mapper.update(row, new LambdaUpdateWrapper<ReturnRequest>()
                .eq(ReturnRequest::getId, requestId)
                .eq(ReturnRequest::getTenantId, tenantId)
                .eq(ReturnRequest::getRequestStatus, from));
        if (updated == 0) throw new ReverseException(ReverseErrorCode.STATE_TRANSITION_INVALID, "并发冲突");
        eventBus.publish(ReverseEvent.of(eventType, tenantId, row.getId(), row.getOrderId(), reason));
        return toView(row);
    }

    private ReverseDtos.RequestView toView(ReturnRequest r) {
        return new ReverseDtos.RequestView(r.getId(), r.getReturnNo(), r.getRequestId(),
                r.getCustomerId(), r.getOrderId(), r.getReturnType(), r.getReason(),
                r.getReturnQty(), r.getRequestStatus(), r.getApproverId(),
                r.getReturnOrderId(), r.getDecisionAt());
    }
}
