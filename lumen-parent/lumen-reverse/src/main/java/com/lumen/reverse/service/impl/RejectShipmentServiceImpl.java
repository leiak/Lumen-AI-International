package com.lumen.reverse.service.impl;

import com.lumen.reverse.ReverseErrorCode;
import com.lumen.reverse.ReverseException;
import com.lumen.reverse.dto.ReverseDtos;
import com.lumen.reverse.service.RejectShipmentService;
import com.lumen.reverse.service.ReturnOrderService;
import com.lumen.reverse.service.ReturnRejectionPort;
import com.lumen.reverse.service.ReturnRequestService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

/**
 * 4.53 拒签自动退运编排实现.
 *
 * <p>事务内完成：幂等建申请 → 按当前态续跑缺失流转 → 生成逆向单 → 端口联动段/转运。
 * 重投（outbox at-least-once）时按申请当前状态续跑，不重复建单/不重复流转。
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class RejectShipmentServiceImpl implements RejectShipmentService {

    private static final String TYPE_REJECT = "REJECT";
    private static final String REASON_CODE = "DELIVERY_REJECT";
    private static final String DEFAULT_REASON = "派送拒签";
    private static final String AUTO_APPROVAL_REASON = "派送拒签自动退运";
    private static final Set<String> ACTIVE_STATES = Set.of(
            "EXECUTING", "RECEIVED", "INSPECTING", "PROCESSED", "REFUNDED");
    private static final Set<String> TERMINAL_STATES = Set.of("REJECTED", "CLOSED");

    private final ReturnRequestService requestService;
    private final ReturnOrderService orderService;
    private final ReturnRejectionPort rejectionPort;

    @Override
    @Transactional
    public ReverseDtos.RequestView triggerFromDeliveryReject(Long tenantId, Long exceptionId,
                                                              Long customerId, Long orderId, String reason) {
        if (tenantId == null || exceptionId == null || customerId == null || orderId == null) {
            throw new ReverseException(ReverseErrorCode.PARAM_INVALID);
        }
        String reasonText = reason == null || reason.isBlank() ? DEFAULT_REASON : reason.trim();
        String requestId = "REJECT-DLV:" + exceptionId;

        ReverseDtos.RequestView view = requestService.create(tenantId, new ReverseDtos.CreateRequest(
                customerId, orderId, TYPE_REJECT, reasonText, REASON_CODE, null, requestId));

        if ("DRAFT".equals(view.requestStatus())) {
            view = requestService.submit(tenantId, view.id());
        }
        if ("PENDING_APPROVAL".equals(view.requestStatus())) {
            view = requestService.approve(tenantId, view.id(),
                    new ReverseDtos.DecisionRequest(0L, AUTO_APPROVAL_REASON));
        }
        if ("APPROVED".equals(view.requestStatus())) {
            view = requestService.dispatch(tenantId, view.id());
        }

        String status = view.requestStatus();
        if (TERMINAL_STATES.contains(status)) {
            log.info("[reject-linkage] 申请处于终态跳过退运联动 tenant={} requestId={} status={}",
                    tenantId, requestId, status);
            return view;
        }
        if (!ACTIVE_STATES.contains(status)) {
            log.warn("[reject-linkage] 申请状态未知跳过退运联动 tenant={} requestId={} status={}",
                    tenantId, requestId, status);
            return view;
        }

        if (view.returnOrderId() == null) {
            orderService.generate(tenantId, view.id());
        }
        rejectionPort.triggerReturnShipment(tenantId, view.id(), view.orderId(), reasonText);
        log.info("[reject-linkage] 拒签退运触发完成 tenant={} requestId={} orderId={}",
                tenantId, requestId, view.orderId());
        return requestService.get(tenantId, view.id());
    }
}
