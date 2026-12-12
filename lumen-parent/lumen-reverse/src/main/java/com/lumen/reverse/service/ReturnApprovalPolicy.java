package com.lumen.reverse.service;

/** EP-R1 退货审批规则端口：默认时限/理由/信用，可插拔租户规则. */
public interface ReturnApprovalPolicy {
    /**
     * 审批判定.
     *
     * @param reason       退货理由
     * @param returnType   退货类型
     * @param creditOk     客户信用是否通过
     * @param withinWindow 是否在时限窗口内（默认 48h）
     * @return true 通过，false 驳回
     */
    boolean approve(String reason, String returnType, boolean creditOk, boolean withinWindow);
}
