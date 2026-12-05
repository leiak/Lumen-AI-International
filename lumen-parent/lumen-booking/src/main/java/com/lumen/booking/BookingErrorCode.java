package com.lumen.booking;

import com.lumen.common.error.ErrorCode;
import lombok.Getter;

/** 订舱操作域错误码. HTTP 状态由枚举统一给出. */
@Getter
public enum BookingErrorCode implements ErrorCode {
    PARAM_INVALID(25001, "订舱参数错误", 400),
    NOT_FOUND(25002, "订舱单据不存在", 404),
    STATE_TRANSITION_INVALID(25003, "非法状态转换", 409),
    ORDER_NOT_CONFIRMED(25004, "委托单未处于可订舱状态", 422),
    CARGO_INVALID(25005, "订舱货物明细不合法", 422),
    DGR_REQUIRED(25006, "危险品缺少 UN 号或危险品申报号", 422),
    GATEWAY_REJECTED(25007, "承运人拒绝订舱", 502),
    GATEWAY_TIMEOUT(25008, "订舱渠道超时", 504),
    SI_NOT_CONFIRMED(25009, "补料未确认", 422),
    VGM_REQUIRED(25010, "VGM 信息不完整", 422),
    BL_RELEASE_NOT_CLEARED(25011, "提单放单门禁未通过", 422),
    CUSTOMER_MISMATCH(25012, "提单不属于当前客户", 403),
    REQUEST_ID_DUPLICATED(25013, "订舱外发幂等键重复", 409),
    CUTOFF_ALREADY_FLAGGED(25014, "截止提醒已处理", 409),
    DOCUMENT_NOT_SUPPORTED(25015, "单证生成暂不支持", 501);

    private final int code;
    private final String message;
    private final int httpStatus;

    BookingErrorCode(int code, String message, int httpStatus) {
        this.code = code;
        this.message = message;
        this.httpStatus = httpStatus;
    }
}
