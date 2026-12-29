package com.lumen.forecast;

import com.lumen.common.error.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 需求预测域错误码（33001 起，避开采购域已用的 31001–31042）. */
@Getter
@RequiredArgsConstructor
public enum ForecastErrorCode implements ErrorCode {

    PARAM_INVALID(33001, "参数无效", 400),
    RUN_NOT_FOUND(33002, "预测批次不存在", 404),
    RUN_STATE_INVALID(33003, "预测批次当前状态不允许该操作", 409),
    RUN_NO_ACTUAL(33004, "预测期间内无实际值，无法校准", 409),
    DIMENSION_INVALID(33005, "预测维度参数无效", 400);

    private final int code;
    private final String message;
    private final int httpStatus;
}
