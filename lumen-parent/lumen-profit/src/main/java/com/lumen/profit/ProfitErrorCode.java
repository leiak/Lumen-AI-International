package com.lumen.profit;

import com.lumen.common.error.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 分润与成本分摊域错误码（34001 起，避开预测域已用的 33001–33005）. */
@Getter
@RequiredArgsConstructor
public enum ProfitErrorCode implements ErrorCode {

    PARAM_INVALID(34001, "参数无效", 400),
    ORDER_NOT_FOUND(34002, "委托单不存在", 404),
    SEGMENT_NOT_FOUND(34003, "段不存在或不可分摊", 400),
    RULE_NOT_FOUND(34004, "分润规则不存在", 404),
    RULE_DUPLICATED(34005, "同一合作方已存在生效分润规则", 409),
    RULE_STATE_INVALID(34006, "分润规则当前状态不允许该操作", 409),
    SNAPSHOT_NOT_FOUND(34007, "利润快照不存在", 404),
    SNAPSHOT_STATE_INVALID(34008, "利润快照当前状态不允许该操作", 409),
    NO_SEGMENTS(34009, "无可用分摊段", 409),
    SHARE_RATE_EXCEEDED(34010, "分润比例合计超过 100%", 409),

    // ---- 4.63 分润结算单 ----
    SETTLEMENT_NOT_FOUND(34011, "分润结算单不存在", 404),
    SETTLEMENT_STATE_INVALID(34012, "分润结算单当前状态不允许该操作", 409),
    SETTLEMENT_EMPTY(34013, "无可结算的分润明细", 409),
    SETTLEMENT_CURRENCY_MIXED(34014, "候选分润明细对应快照币种不一致", 400);

    private final int code;
    private final String message;
    private final int httpStatus;
}
