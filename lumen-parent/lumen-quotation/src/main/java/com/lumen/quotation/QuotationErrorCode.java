package com.lumen.quotation;

import com.lumen.common.error.ErrorCode;
import lombok.Getter;

/** 询价报价域错误码. HTTP 状态由枚举统一给出, 由 GlobalExceptionHandler 落到响应. */
@Getter
public enum QuotationErrorCode implements ErrorCode {
    PARAM_INVALID(24001, "询价报价参数错误", 400),
    INQUIRY_NOT_FOUND(24002, "询价单不存在", 404),
    QUOTATION_NOT_FOUND(24003, "报价单不存在", 404),
    STATE_TRANSITION_INVALID(24004, "非法状态转换", 409),
    ALREADY_CONVERTED(24005, "报价已转委托", 409),
    QUOTATION_EXPIRED(24006, "报价已过期", 410),
    FORBIDDEN(24007, "无权限访问该询价报价", 403),
    MARGIN_BELOW_FLOOR(24008, "毛利率低于护栏", 422),
    FX_RATE_MISSING(24009, "汇率缺失", 422),
    EMPTY_ITEMS(24010, "报价费用项为空", 422),
    QUOTATION_ZERO_PRICE(24011, "报价售价为 0", 422),
    RATE_NOT_FOUND(24012, "未匹配到有效运价", 422),
    APPROVAL_REQUIRED(24013, "报价需要主管审批", 422),
    CREDIT_NOT_CONFIGURED(24014, "客户授信额度未配置", 422),
    CREDIT_INSUFFICIENT(24015, "客户授信额度不足", 422);

    private final int code;
    private final String message;
    private final int httpStatus;

    QuotationErrorCode(int code, String message, int httpStatus) {
        this.code = code;
        this.message = message;
        this.httpStatus = httpStatus;
    }
}
