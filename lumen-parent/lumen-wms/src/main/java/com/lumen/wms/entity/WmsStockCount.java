package com.lumen.wms.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/** WMS 盘点单主表（4.54）：DRAFT → COUNTING → SUBMITTED → ADJUSTED/CLOSED. */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("wms_stock_count")
public class WmsStockCount extends BaseEntity {

    private String countNo;

    private Long warehouseId;

    private Long scopeLocationId;

    private Long scopeItemId;

    private String status;

    private String remark;

    private LocalDateTime startedAt;

    private LocalDateTime submittedAt;

    private LocalDateTime adjustedAt;

    private LocalDateTime closedAt;

    private LocalDateTime cancelledAt;
}
