package com.lumen.procurement;

import com.lumen.common.error.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 采购供应域错误码 (31001 起号，reverse 30014 上界之后). */
@Getter
@RequiredArgsConstructor
public enum ProcurementErrorCode implements ErrorCode {
    PARAM_INVALID(31001, "参数无效", 400),
    SUPPLIER_NOT_FOUND(31002, "供应商不存在", 404),
    SUPPLIER_INACTIVE(31003, "供应商已停用", 409),
    DUPLICATE_SUPPLIER(31004, "供应商编码已存在", 409),
    CONTRACT_NOT_FOUND(31005, "采购合同不存在", 404),
    CONTRACT_INACTIVE(31006, "采购合同未生效", 409),
    CONTRACT_SUPPLIER_MISMATCH(31007, "合同与供应商不匹配", 400),
    CONTRACT_DATE_INVALID(31008, "合同有效期无效", 400),
    REQUEST_NOT_FOUND(31009, "采购申请不存在", 404),
    DUPLICATE_REQUEST(31010, "采购申请已存在", 409),
    REQUEST_ITEM_INVALID(31011, "采购申请明细无效", 400),
    REQUEST_STATE_INVALID(31012, "采购申请状态不允许该操作", 409),
    BUDGET_EXCEEDED(31013, "采购金额超出预算", 409),
    APPROVAL_REQUIRED(31014, "审批人不能为空", 400),
    APPROVAL_REJECTED(31015, "审批未通过", 409),
    ORDER_NOT_FOUND(31016, "采购订单不存在", 404),
    ORDER_STATE_INVALID(31017, "采购订单状态不允许该操作", 409),
    RECEIVE_QTY_EXCEEDED(31018, "收货数量超出订单数量", 400),
    QUALITY_STATUS_INVALID(31019, "质量状态无效", 400),
    SUPPLIER_PORTAL_FORBIDDEN(31020, "无权访问该供应商数据", 404),
    QUALITY_CLAIM_NOT_FOUND(31021, "质量扣款单不存在", 404),
    QUALITY_CLAIM_NOT_ELIGIBLE(31022, "质检合格的明细行不可发起质量扣款", 400),
    QUALITY_CLAIM_STATE_INVALID(31023, "质量扣款单当前状态不允许该操作", 409),
    QUALITY_CLAIM_PENALTY_INVALID(31024, "扣款比例须在 (0, 1] 之间", 400),
    QUALITY_CLAIM_SETTLE_FAILED(31025, "质量扣款结算失败", 409),
    CONTRACT_VERSION_NOT_FOUND(31026, "合同版本不存在", 404),
    CONTRACT_VERSION_STATE_INVALID(31027, "合同版本当前状态不允许该操作", 409),
    CONTRACT_NOT_SIGNED(31028, "合同未完成双签，不可用于采购转单", 409),
    CONTRACT_SIGNATURE_INVALID(31029, "签署角色或版本摘要无效", 400),
    CONTRACT_VERSION_ACTIVE_EXISTS(31030, "合同已存在生效版本", 409),
    RFQ_NOT_FOUND(31031, "询比价单不存在", 404),
    RFQ_STATE_INVALID(31032, "询比价单当前状态或截止时间不允许该操作", 409),
    RFQ_ITEMS_INVALID(31033, "询价需求明细无效", 400),
    RFQ_SUPPLIERS_INVALID(31034, "受邀供应商无效", 400),
    RFQ_SUPPLIER_NOT_INVITED(31035, "供应商未被邀请参与本询价", 400),
    RFQ_QUOTE_NOT_FOUND(31036, "报价不存在", 404),
    RFQ_QUOTE_STATE_INVALID(31037, "报价当前状态不允许该操作", 409),
    RFQ_QUOTE_ITEMS_INVALID(31038, "报价明细与原询价不一致或单价无效", 400),
    RFQ_NO_QUOTES(31039, "本轮无有效报价，不可截止", 409),
    RFQ_QUOTE_NOT_AWARDABLE(31040, "该报价不可授标", 409),
    RFQ_NOT_AWARDED(31041, "询比价单未授标，不可转采购订单", 409),
    RFQ_PR_INVALID(31042, "关联采购申请不存在或未审批通过", 400);

    private final int code;
    private final String message;
    private final int httpStatus;
}
