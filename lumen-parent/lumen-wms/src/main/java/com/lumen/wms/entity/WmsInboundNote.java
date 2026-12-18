package com.lumen.wms.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 入库单主表.
 *
 * <p>状态字段 {@code status} 字符串取值对应 {@link com.lumen.wms.enums.WmsInboundStatus} 枚举；
 * 状态机迁移在 T3.4 中实现.
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("wms_inbound_note")
public class WmsInboundNote extends BaseEntity {

    private String no;

    private Long customerId;

    private Long warehouseId;

    /** 采购订单 id（4.43 采购入库接线；手工入库单为 null）. */
    private Long sourcePoId;

    private String status;

    private LocalDateTime arrivedAt;

    private LocalDateTime completedAt;

    private String remark;
}
