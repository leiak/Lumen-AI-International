package com.lumen.segment;

import com.lumen.common.error.ErrorCode;
import lombok.Getter;

/** 多式联运段域错误码（28001 起，避开报关 27xxx）. */
@Getter
public enum SegmentErrorCode implements ErrorCode {
    PARAM_INVALID(28001, "段参数错误", 400),
    NOT_FOUND(28002, "段不存在", 404),
    STATE_TRANSITION_INVALID(28003, "非法段状态转换", 409),
    REQUEST_DUPLICATED(28004, "幂等键重复", 409),
    SEGMENT_NO_DUPLICATED(28005, "段序号重复", 409),
    ORDER_NOT_FOUND(28006, "委托单不存在", 404),
    HANDOVER_SEGMENT_INVALID(28007, "交接段无效或不属于同一委托单", 422),
    HANDOVER_TYPE_INVALID(28008, "交接类型无效", 422),
    MODE_INVALID(28009, "段运输模式无效", 422),
    GATEWAY_REJECTED(28010, "段网关拒绝", 502),
    CUSTOMER_MISMATCH(28011, "段不属于当前客户", 403);

    private final int code;
    private final String message;
    private final int httpStatus;

    SegmentErrorCode(int code, String message, int httpStatus) {
        this.code = code;
        this.message = message;
        this.httpStatus = httpStatus;
    }
}
