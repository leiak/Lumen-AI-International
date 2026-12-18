package com.lumen.finance.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 供应商应付域 DTO (Iteration 4.43). */
public final class PayableDtos {
    private PayableDtos() {}

    /**
     * 应付单视图 — list/get/approve/pay/cancel 通用出参.
     *
     * @param id           主键
     * @param payableNo    AP 编号
     * @param poId         采购订单 id
     * @param supplierId   供应商 id
     * @param amount       应付金额
     * @param currencyCode 币种
     * @param status       OPEN / APPROVED / PAID / CANCELLED
     * @param approvedAt   财务确认时间
     * @param paidAt       付款核销时间
     * @param cancelReason 取消原因
     * @param remark       备注
     * @param createdAt    创建时间
     */
    public record View(
            Long id,
            String payableNo,
            Long poId,
            Long supplierId,
            BigDecimal amount,
            String currencyCode,
            String status,
            LocalDateTime approvedAt,
            LocalDateTime paidAt,
            String cancelReason,
            String remark,
            LocalDateTime createdAt
    ) {}
}
