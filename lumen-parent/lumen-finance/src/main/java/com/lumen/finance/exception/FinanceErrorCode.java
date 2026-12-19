package com.lumen.finance.exception;

import com.lumen.common.error.ErrorCode;
import lombok.Getter;

/**
 * Finance 模块业务错误码 (Iteration 4.3.1).
 *
 * <p>错误码区间: 404_001..404_007 (404) / 400_001..400_023 (400) / 409_001..409_005 (409),
 * 6 位 HTTP-status-prefixed 编码, 与 lumen-cs CsErrorCode 风格一致.
 * 4.3.1 范围 12 个 code, 4.3.2/4.3.3/4.5C-2 续号.
 *
 * <p>HTTP 状态码由 {@link #httpStatus} 字段决定 (lumen-common GlobalExceptionHandler 自动映射).
 */
@Getter
public enum FinanceErrorCode implements ErrorCode {
    RULE_NOT_FOUND                    (404_001, "Rule not found",                           404),
    RULE_ITEM_NOT_FOUND               (404_002, "Rule item not found",                      404),
    ACCRUAL_NOT_FOUND                 (404_003, "Accrual not found",                        404),
    INVOICE_NOT_FOUND                 (404_004, "Invoice not found",                        404),
    EXPRESSION_INVALID                (400_001, "Expression invalid",                       400),
    EXPRESSION_TIMEOUT                (400_002, "Expression evaluation timeout",            400),
    EXPRESSION_UNKNOWN_VARIABLE       (400_003, "Expression references unknown variable",   400),
    DUPLICATE_RULE                    (409_001, "Rule for (tenant, business_type, direction, counterparty_type, effective_from) already exists", 409),
    INVOICE_NO_CONFLICT               (409_002, "Invoice number generation conflict after 3 retries", 409),
    INVALID_STATE_TRANSITION          (409_003, "Invalid state transition for billing invoice", 409),
    /** 4.5C-1 — 应计已转为单据 (CONVERTED) 或开票中 (LOCKED), 不可再冲销。 */
    ACCRUAL_ALREADY_CONVERTED         (409_004, "Accrual 已转为单据，不可冲销",                       409),
    RULE_NOT_ACTIVE                   (400_004, "Rule is not in ACTIVE status",             400),
    EXPRESSION_SANDBOX_VIOLATION      (400_005, "Expression violates sandbox policy",       400),
    INVOICE_REJECT_REASON_REQUIRED    (400_006, "Invoice reject reason is required",       400),
    RATE_UNAVAILABLE                  (400_007, "汇率数据不可用 (Rate unavailable)",          400),
    RATE_SYNC_FAILED                  (400_008, "汇率同步失败 (Rate sync failed)",            400),
    L1_L2_SAME_OPERATOR               (400_009, "L1 与 L2 不能同一操作员 (L1/L2 same operator)", 400),
    TAX_RATE_NOT_FOUND                (400_010, "税率未配置 (Tax rate not found)",            400),
    // ====== 4.3.2 PR4 — AdjustmentService 新增 ======
    ADJUSTMENT_AMOUNT_INVALID         (400_011, "调账单金额必须为正 (Adjustment amount must be positive)", 400),
    ADJUSTMENT_REASON_REQUIRED        (400_012, "调账单原因至少 10 字符 (Adjustment reason required, min 10 chars)", 400),
    ADJUSTMENT_CURRENCY_MISMATCH      (400_013, "调账单币种必须与源单据一致 (Adjustment currency must match source invoice)", 400),
    ADJUSTMENT_SOURCE_NOT_APPROVED    (400_014, "源单据未达 L2_APPROVED 不可调账 (Source invoice must be L2_APPROVED)", 400),
    ADJUSTMENT_NOT_FOUND              (400_015, "调账单未找到 (Adjustment not found)",            400),
    // ====== 4.4 PR1 — PaymentRecord + MonthlyClosing + Reconciliation 新增 ======
    MONTH_NOT_FOUND                   (400_016, "会计期间无月结记录 (Monthly closing not found)",          400),
    MONTH_ALREADY_CLOSED              (400_017, "会计期间已 CLOSED (4.4 暂不锁, 5.x 启用)",              400),
    MONTH_NOT_IN_PROGRESS             (400_018, "月结状态非法跃迁 (Illegal monthly closing transition)", 400),
    PAYMENT_RECORD_DUPLICATE          (400_019, "支付记录重复 (uk_payment 冲突)",                       400),
    RECONCILIATION_NO_DATA            (400_020, "对账期间无数据 (No reconciliation data)",               400),
    REPORT_EMPTY                      (400_021, "报表无数据 (4.4 暂不抛, 5.x 启用)",                    400),
    // ====== 4.4 PR1 — 通用 BAD_REQUEST / NOT_FOUND ======
    // 注: 4.5C-2.1 缺口 #8 之后, PaymentRecordService 不再复用 NOT_FOUND ——
    // 它改抛专用的 PAYMENT_RECORD_NOT_FOUND (404_007)。NOT_FOUND 至今仍被
    // ReconciliationServiceImpl.get 使用着, 保留。
    BAD_REQUEST                       (400_022, "请求参数非法 (Bad request)",                          400),
    NOT_FOUND                         (404_005, "资源不存在 (Resource not found)",                     404),
    // ====== 4.4 PR2 — ReportService 新增 ======
    REPORT_GENERATION_FAILED          (400_023, "报表生成失败 (Report generation failed)",             400),
    // ====== 4.5C-2 — 商家门户对账 / 发票 / 付款 新增 ======
    /** 商家门户: 对账单不存在, **或** 存在但不属于该 counterparty (两者同一码, 不泄漏存在性)。 */
    RECONCILIATION_NOT_FOUND          (404_006, "对账单未找到 (Reconciliation not found)",         404),
    /**
     * 商家门户 / 管理端: 付款记录不存在, **或** 存在但不属于该租户 / 该 counterparty。
     *
     * <p><b>4.5C-2 门户侧预留 → 4.5C-2.1 缺口 #8 启用</b>: 本码在 4.5C-2 引入时是
     * 纯预留 —— 全仓没有任何地方抛它, admin 侧的 {@code PaymentRecordServiceImpl.get}
     * 抛的是通用的 {@link #NOT_FOUND} (404_005), 与
     * {@code BillingPaymentRecordController} 的 javadoc 文本不符。
     * 4.5C-2.1 修正了这个既有的文案/实现不符: {@code PaymentRecordServiceImpl.get}
     * 现在抛本码 (404_007), 与 controller 的 javadoc 对上。
     *
     * <p>门户侧无需改动 —— {@code CustomerExceptionHandler} 的
     * {@code FINANCE_TO_PORTAL} 映射表已含本码 (→ {@code PortalErrorCode.PAYMENT_NOT_FOUND})。
     */
    PAYMENT_RECORD_NOT_FOUND          (404_007, "付款记录未找到 (Payment record not found)",     404),
    /** 4.5C-2 — 对账单当前不可提异议: 期间未闭期 / 状态非 ADJUSTMENT_CREATED / 已提过 / 无关联调账单 / 调账单状态不可用。 */
    RECON_NOT_DISPUTABLE              (409_005, "对账单当前不可提异议 (Reconciliation not disputable)", 409),
    // ====== 4.43 — 供应商应付域 (t_payable) ======
    PAYABLE_NOT_FOUND                 (404_008, "供应商应付单未找到 (Supplier payable not found)", 404),
    PAYABLE_AMOUNT_INVALID            (400_024, "应付金额非法 (Payable amount must be >= 0)", 400),
    PAYABLE_STATE_INVALID             (409_006, "应付单当前状态不可执行该操作 (Supplier payable state invalid)", 409),
    // ====== 4.46 — 应付冲销 / 红冲 (t_payable_reversal) ======
    REVERSAL_AMOUNT_INVALID           (400_025, "冲销/红冲金额必须 > 0 (Reversal amount must be > 0)", 400),
    REVERSAL_EXCEEDS_ORIGINAL         (400_026, "累计冲销/红冲金额超过原应付单金额 (Reversal exceeds original)", 400),
    PAYABLE_ALREADY_REVERSED          (409_007, "应付单已整单冲销 (Supplier payable already reversed)", 409);

    private final int code;
    private final String message;
    private final int httpStatus;

    FinanceErrorCode(int code, String message, int httpStatus) {
        this.code = code;
        this.message = message;
        this.httpStatus = httpStatus;
    }
}
