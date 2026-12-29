package com.lumen.wms.error;

import com.lumen.common.error.ErrorCode;
import lombok.Getter;

/**
 * WMS 模块业务错误码.
 *
 * <p>遵循 lumen-common 约定（见 {@link com.lumen.common.error.ErrorCode} 与
 * {@link com.lumen.rbac.error.RbacErrorCode}），由 {@code GlobalExceptionHandler}
 * 捕获 {@link com.lumen.wms.exception.WmsException} 并映射为对应 HTTP 状态码.
 *
 * <p>错误码区间：50001-50099（WMS 业务域）.
 */
@Getter
public enum WmsErrorCode implements ErrorCode {
    WAREHOUSE_NOT_FOUND         (50001, "仓库未找到", 404),
    LOCATION_NOT_FOUND          (50002, "库位未找到", 404),
    ITEM_NOT_FOUND              (50003, "货品未找到", 404),
    CUSTOMER_NOT_FOUND          (50004, "客户未找到", 404),
    DUPLICATE_CODE              (50005, "唯一编码重复", 409),
    INVENTORY_NOT_FOUND         (50006, "库存未找到", 404),
    INSUFFICIENT_INVENTORY      (50007, "库存不足", 409),
    INBOUND_NOT_FOUND           (50008, "入库单未找到", 404),
    INBOUND_LINE_NOT_FOUND      (50009, "入库单行未找到", 404),
    INBOUND_DUPLICATE_NO        (50010, "入库单号重复", 409),
    INVENTORY_ADJUST_NOT_FOUND  (50011, "库存调整单未找到", 404),
    INVENTORY_ADJUST_LINE_NOT_FOUND (50012, "库存调整单行未找到", 404),
    INVENTORY_ADJUST_DUPLICATE_NO(50013, "库存调整单号重复", 409),
    THRESHOLD_CONFIG_NOT_FOUND  (50014, "阈值配置未找到", 404),
    ILLEGAL_NOTE_STATE          (50015, "非法单据状态: %s", 409),
    OUTBOUND_NOT_FOUND          (50016, "出库单未找到", 404),
    OUTBOUND_DUPLICATE_NO       (50017, "出库单号重复", 409),
    // ---- 4.54 库内作业 ----
    MOVE_NOT_FOUND              (50018, "移库单未找到", 404),
    MOVE_LINE_NOT_FOUND         (50019, "移库单行未找到", 404),
    MOVE_LOCATION_INVALID       (50020, "移库库位无效", 409),
    WAVE_NOT_FOUND              (50021, "拣货波次未找到", 404),
    WAVE_TASK_NOT_FOUND         (50022, "拣货任务未找到", 404),
    WAVE_NOTE_INVALID           (50023, "出库单不可加入波次", 409),
    STOCK_COUNT_NOT_FOUND       (50024, "盘点单未找到", 404),
    STOCK_COUNT_LINE_NOT_FOUND  (50025, "盘点行未找到", 404),
    STOCK_COUNT_DUPLICATE_LINE  (50026, "盘点行重复（同库位+货品）", 409),
    STOCK_COUNT_NO_LINES        (50027, "盘点单无可盘点库存行", 409),
    STOCK_COUNT_UNCOUNTED       (50028, "存在未录入实盘数的盘点行", 409),
    STOCK_COUNT_HAS_DIFF        (50029, "存在差异，不能直接关闭", 409),
    STOCK_COUNT_NO_DIFF         (50030, "无差异，无需调整", 409),
    STOCK_COUNT_SCOPE_INVALID   (50031, "盘点范围无效", 409);

    private final int code;
    private final String message;
    private final int httpStatus;

    WmsErrorCode(int code, String message, int httpStatus) {
        this.code = code;
        this.message = message;
        this.httpStatus = httpStatus;
    }
}
