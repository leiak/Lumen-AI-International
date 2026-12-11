package com.lumen.customs;

import com.lumen.common.error.ErrorCode;
import lombok.Getter;

/** 报关与关务域错误码（27001 起，避开订舱 25xxx / 跟踪 26xxx）. */
@Getter
public enum CustomsErrorCode implements ErrorCode {
    PARAM_INVALID(27001, "报关参数错误", 400),
    NOT_FOUND(27002, "报关单据不存在", 404),
    STATE_TRANSITION_INVALID(27003, "非法状态转换", 409),
    REQUEST_DUPLICATED(27004, "申报幂等键重复", 409),
    HS_NOT_FOUND(27005, "HS 编码不存在或未生效", 422),
    REGULATION_DOC_REQUIRED(27006, "缺少监管证件号", 422),
    COMPLIANCE_FAILED(27007, "合规检查未通过", 422),
    DANGEROUS_REQUIRES_PERMIT(27008, "危险品缺少监管许可", 422),
    DOCUMENT_NOT_VERIFIED(27009, "单证未核验齐全", 422),
    GATEWAY_REJECTED(27010, "单一窗口拒绝申报", 502),
    CUSTOMER_MISMATCH(27011, "报关单不属于当前客户", 403);

    private final int code;
    private final String message;
    private final int httpStatus;

    CustomsErrorCode(int code, String message, int httpStatus) {
        this.code = code;
        this.message = message;
        this.httpStatus = httpStatus;
    }
}
