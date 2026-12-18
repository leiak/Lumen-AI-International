package com.lumen.handling;

import com.lumen.common.error.ErrorCode;
import lombok.Getter;

/** 装卸与换装转运域错误码（29001 起，避开段域 28xxx）. */
@Getter
public enum HandlingErrorCode implements ErrorCode {
    PARAM_INVALID(29001, "装卸转运参数错误", 400),
    NOT_FOUND(29002, "转运任务/作业不存在", 404),
    STATE_TRANSITION_INVALID(29003, "非法状态转换", 409),
    REQUEST_DUPLICATED(29004, "幂等键重复", 409),
    ORDER_NOT_FOUND(29005, "委托单不存在", 404),
    SEGMENT_NOT_FOUND(29006, "段不存在或不属于委托单", 404),
    RESOURCE_NOT_FOUND(29007, "装卸资源不存在", 404),
    RESOURCE_CONFLICT(29008, "装卸资源已被占用", 409),
    HUB_NOT_FOUND(29009, "中转节点不存在", 404),
    HUB_FULL(29010, "中转节点满负荷或关闭", 422),
    TASK_NOT_READY(29011, "转运任务状态不允许该操作", 409),
    CUSTOMER_MISMATCH(29012, "转运任务不属于当前客户", 403),
    DUPLICATE_NO(29013, "枢纽/资源编号已存在", 409),
    HUB_IN_USE(29014, "中转节点仍被资源或转运任务引用", 409),
    RESOURCE_IN_USE(29015, "装卸资源占用中不可删除", 409);

    private final int code;
    private final String message;
    private final int httpStatus;

    HandlingErrorCode(int code, String message, int httpStatus) {
        this.code = code;
        this.message = message;
        this.httpStatus = httpStatus;
    }
}
