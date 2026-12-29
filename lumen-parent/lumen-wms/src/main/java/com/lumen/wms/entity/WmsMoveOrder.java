package com.lumen.wms.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/** WMS 移库单主表（4.54）：同仓库位间移库，DRAFT → DONE/CANCELLED. */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("wms_move_order")
public class WmsMoveOrder extends BaseEntity {

    private String moveNo;

    private Long warehouseId;

    private String status;

    private String reason;

    private String remark;

    private LocalDateTime executedAt;

    private LocalDateTime cancelledAt;
}
