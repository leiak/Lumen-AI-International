package com.lumen.procurement.service;

import java.math.BigDecimal;

/** EP-P1 采购审批策略：预算闸门 + 金额分级，租户可覆盖. */
public interface PurchaseApprovalPolicy {
    /**
     * @param reqType       采购类型
     * @param amount        申请总额
     * @param budgetAmount  预算金额
     * @param approvalLevel 审批级别（DIRECTOR/MANAGER，可为空）
     */
    boolean approve(String reqType, BigDecimal amount, BigDecimal budgetAmount, String approvalLevel);
}
