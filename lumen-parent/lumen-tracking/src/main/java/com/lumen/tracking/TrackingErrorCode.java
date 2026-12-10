package com.lumen.tracking;

import com.lumen.common.error.ErrorCode;
import lombok.Getter;

/** 跟踪与异常域错误码. HTTP 状态由枚举统一给出. */
@Getter
public enum TrackingErrorCode implements ErrorCode {
    PARAM_INVALID(26001, "跟踪参数错误", 400),
    NOT_FOUND(26002, "跟踪单据不存在", 404),
    STATE_TRANSITION_INVALID(26003, "非法状态转换", 409),
    REQUEST_DUPLICATED(26004, "入站事件幂等键重复", 409),
    ORDER_NOT_FOUND(26005, "委托单不存在", 422),
    EXCEPTION_SEVERITY_INVALID(26006, "异常等级不合法", 422),
    ETA_THRESHOLD_NOT_MET(26007, "ETA 变化未超阈值", 422),
    CUSTOMER_MISMATCH(26008, "跟踪事件不属于当前客户", 403),
    SLA_NOT_DUE(26009, "SLA 尚未超时", 422),
    ALREADY_CLOSED(26010, "异常已关闭", 409);

    private final int code;
    private final String message;
    private final int httpStatus;

    TrackingErrorCode(int code, String message, int httpStatus) {
        this.code = code;
        this.message = message;
        this.httpStatus = httpStatus;
    }
}
