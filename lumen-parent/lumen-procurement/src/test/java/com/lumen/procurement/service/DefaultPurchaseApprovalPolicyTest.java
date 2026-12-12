package com.lumen.procurement.service;

import com.lumen.procurement.service.impl.DefaultPurchaseApprovalPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** EP-P1 默认审批策略单测. */
class DefaultPurchaseApprovalPolicyTest {

    private final PurchaseApprovalPolicy policy =
            new DefaultPurchaseApprovalPolicy(BigDecimal.valueOf(100000));

    @Test
    @DisplayName("预算内且低于阈值通过")
    void withinBudgetAndThreshold() {
        assertThat(policy.approve("PACKAGING", BigDecimal.valueOf(50000),
                BigDecimal.valueOf(80000), "MANAGER")).isTrue();
    }

    @Test
    @DisplayName("超预算拒绝")
    void overBudget() {
        assertThat(policy.approve("PACKAGING", BigDecimal.valueOf(90000),
                BigDecimal.valueOf(80000), "DIRECTOR")).isFalse();
    }

    @Test
    @DisplayName("超阈值必须有 DIRECTOR")
    void directorRequiredAboveThreshold() {
        assertThat(policy.approve("PACKAGING", BigDecimal.valueOf(150000),
                BigDecimal.valueOf(200000), "MANAGER")).isFalse();
        assertThat(policy.approve("PACKAGING", BigDecimal.valueOf(150000),
                BigDecimal.valueOf(200000), "DIRECTOR")).isTrue();
    }

    @Test
    @DisplayName("零金额拒绝")
    void zeroAmountRejected() {
        assertThat(policy.approve("PACKAGING", BigDecimal.ZERO,
                BigDecimal.valueOf(100), "DIRECTOR")).isFalse();
    }
}
