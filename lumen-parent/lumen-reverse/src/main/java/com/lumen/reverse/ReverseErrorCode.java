package com.lumen.reverse;

import com.lumen.common.error.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 逆向物流域错误码 (30001 起号，handling 29012 上界之后). */
@Getter
@RequiredArgsConstructor
public enum ReverseErrorCode implements ErrorCode {
    PARAM_INVALID(30001, "参数无效", 400),
    REQUEST_NOT_FOUND(30002, "退货申请不存在", 404),
    ORDER_NOT_FOUND(30003, "委托单不存在", 404),
    RETURN_ORDER_NOT_FOUND(30004, "逆向单不存在", 404),
    DUPLICATE_REQUEST(30005, "退货申请已存在", 409),
    RETURN_TYPE_INVALID(30006, "退货类型无效", 400),
    STATE_TRANSITION_INVALID(30007, "状态转换不合法", 409),
    APPROVAL_REJECTED(30008, "审批未通过", 409),
    APPROVAL_REQUIRED(30009, "审批人不能为空", 400),
    CUSTOMER_MISMATCH(30010, "客户不匹配", 403),
    AMOUNT_EXCEEDS_VALUE(30011, "退款金额超出收货价值", 400),
    INSPECTION_REQUIRED(30012, "质检结论不能为空", 400),
    DISPOSITION_INVALID(30013, "处置方式无效", 400),
    ITEM_QTY_INVALID(30014, "明细数量无效", 400);

    private final int code;
    private final String message;
    private final int httpStatus;
}
