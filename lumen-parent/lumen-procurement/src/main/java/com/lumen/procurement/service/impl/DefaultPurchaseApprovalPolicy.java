package com.lumen.procurement.service.impl;

import com.lumen.procurement.service.PurchaseApprovalPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * EP-P1 默认审批策略：预算闸门 + 金额分级。
 *
 * <p>金额 ≤ 阈值：审批人通过即可；金额 &gt; 阈值：必须 {@code approvalLevel=DIRECTOR}。
 * 阈值可用 {@code lumen.procurement.approval-threshold} 覆盖（默认 100000）。
 */
@Component
public class DefaultPurchaseApprovalPolicy implements PurchaseApprovalPolicy {

    private final BigDecimal directorThreshold;

    public DefaultPurchaseApprovalPolicy(
            @Value("${lumen.procurement.approval-threshold:100000}") BigDecimal directorThreshold) {
        this.directorThreshold = directorThreshold == null
                ? BigDecimal.valueOf(100000) : directorThreshold;
    }

    @Override
    public boolean approve(String reqType, BigDecimal amount, BigDecimal budgetAmount, String approvalLevel) {
        if (amount == null || budgetAmount == null) return false;
        if (amount.compareTo(BigDecimal.ZERO) <= 0) return false;
        if (amount.compareTo(budgetAmount) > 0) return false;
        if (amount.compareTo(directorThreshold) > 0) {
            return "DIRECTOR".equalsIgnoreCase(approvalLevel);
        }
        return true;
    }
}
