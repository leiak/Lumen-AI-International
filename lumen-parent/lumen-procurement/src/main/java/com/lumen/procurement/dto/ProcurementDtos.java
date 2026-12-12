package com.lumen.procurement.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 采购供应域 DTO 集合. */
public final class ProcurementDtos {
    private ProcurementDtos() {}

    // ---------------------------- 供应商 ----------------------------
    public record CreateSupplierRequest(
            String code,
            String name,
            String contactName,
            String contactPhone,
            String email,
            String category,
            String paymentTerms,
            String remark) {}

    public record ChangeStatusRequest(String status) {}

    public record SupplierView(
            Long id,
            String supplierNo,
            String name,
            String contactName,
            String contactPhone,
            String email,
            String category,
            String status,
            String paymentTerms,
            String remark) {}

    // ---------------------------- 合同 ----------------------------
    public record CreateContractRequest(
            Long supplierId,
            BigDecimal contractAmount,
            String currencyCode,
            LocalDate validFrom,
            LocalDate validTo,
            String terms) {}

    public record ContractView(
            Long id,
            String contractNo,
            Long supplierId,
            BigDecimal contractAmount,
            String currencyCode,
            LocalDate validFrom,
            LocalDate validTo,
            String terms,
            String status) {}

    // ---------------------------- 采购申请 ----------------------------
    public record RequestItemRequest(
            String sku,
            String itemName,
            BigDecimal qty,
            BigDecimal unitPrice,
            String uom) {}

    public record CreateRequestRequest(
            String requestId,
            Long requestedBy,
            String reqType,
            BigDecimal budgetAmount,
            String currencyCode,
            String remark,
            List<RequestItemRequest> items) {}

    public record DecisionRequest(Long approverId, String approvalLevel, String reason) {}

    public record ConvertRequest(Long supplierId, Long contractId, LocalDate eta, String remark) {}

    public record RequestItemView(
            Long id,
            String sku,
            String itemName,
            BigDecimal qty,
            BigDecimal unitPrice,
            BigDecimal amount,
            String uom) {}

    public record RequestView(
            Long id,
            String prNo,
            String requestId,
            Long requestedBy,
            String reqType,
            BigDecimal budgetAmount,
            BigDecimal totalAmount,
            String currencyCode,
            String requestStatus,
            Long approverId,
            LocalDateTime decisionAt,
            String decisionReason,
            Long poId,
            String remark,
            List<RequestItemView> items) {}

    // ---------------------------- 采购订单 ----------------------------
    public record ReceiveLine(String sku, BigDecimal qty, String qualityStatus, String remark) {}

    public record ReceiveRequest(Long receivedBy, String remark, List<ReceiveLine> lines) {}

    public record CancelRequest(String reason) {}

    public record OrderItemView(
            Long id,
            String sku,
            String itemName,
            BigDecimal qty,
            BigDecimal unitPrice,
            BigDecimal amount,
            BigDecimal receivedQty,
            String qualityStatus,
            String uom,
            String remark) {}

    public record OrderView(
            Long id,
            String poNo,
            Long prId,
            Long supplierId,
            Long contractId,
            String poStatus,
            BigDecimal orderAmount,
            String currencyCode,
            LocalDate eta,
            LocalDateTime receivedAt,
            String cancelReason,
            String remark,
            List<OrderItemView> items) {}
}
