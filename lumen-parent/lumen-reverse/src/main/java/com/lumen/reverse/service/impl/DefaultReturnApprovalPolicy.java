package com.lumen.reverse.service.impl;

import com.lumen.reverse.service.ReturnApprovalPolicy;
import org.springframework.stereotype.Component;

import java.util.Set;

/** 默认退货审批规则：理由非空、类型合法、信用通过、时限窗口内. */
@Component
public class DefaultReturnApprovalPolicy implements ReturnApprovalPolicy {
    private static final Set<String> TYPES = Set.of(
            "NO_REASON_7D", "QUALITY", "WRONG_SHIP", "EXCHANGE", "REJECT");

    @Override
    public boolean approve(String reason, String returnType, boolean creditOk, boolean withinWindow) {
        return reason != null && !reason.isBlank()
                && returnType != null && TYPES.contains(returnType)
                && creditOk && withinWindow;
    }
}
