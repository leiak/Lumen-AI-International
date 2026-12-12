package com.lumen.reverse.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 逆向物流域 DTO 集合. */
public final class ReverseDtos {
    private ReverseDtos() {}

    /** 创建退货申请. */
    public record CreateRequest(
            Long customerId,
            Long orderId,
            String returnType,
            String reason,
            String reasonCode,
            BigDecimal returnQty,
            String requestId) {}

    /** 审批决策. */
    public record DecisionRequest(Long approverId, String reason) {}

    /** 收货明细行. */
    public record ReceiveItem(String sku, BigDecimal qty, String batchNo) {}

    /** 收货验收. */
    public record ReceiveRequest(List<ReceiveItem> items) {}

    /** 处置明细行. */
    public record DisposeItem(String sku, BigDecimal processedQty, String disposition) {}

    /** 质检处置. */
    public record DisposeRequest(
            Long inspectedBy,
            String result,
            String disposition,
            String remark,
            List<DisposeItem> items) {}

    /** 退费. */
    public record RefundRequest(BigDecimal amount) {}

    /** 退货申请视图. */
    public record RequestView(
            Long id,
            String returnNo,
            String requestId,
            Long customerId,
            Long orderId,
            String returnType,
            String reason,
            BigDecimal returnQty,
            String requestStatus,
            Long approverId,
            Long returnOrderId,
            LocalDateTime decisionAt) {}

    /** 逆向单视图. */
    public record OrderView(
            Long id,
            String returnOrderNo,
            Long requestRef,
            String originType,
            String returnOrderStatus,
            BigDecimal returnFreight,
            BigDecimal refundAmount,
            List<ItemView> items) {}

    /** 逆向明细视图. */
    public record ItemView(
            Long id,
            Long returnOrderId,
            String sku,
            BigDecimal qty,
            String batchNo,
            String disposition,
            BigDecimal processedQty) {}

    /** 质检处置视图. */
    public record InspectionView(
            Long id,
            Long returnOrderId,
            Long inspectedBy,
            String result,
            String disposition,
            String remark) {}
}
