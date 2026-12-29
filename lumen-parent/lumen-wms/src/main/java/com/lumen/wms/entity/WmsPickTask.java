package com.lumen.wms.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** WMS 拣货任务（4.54）：按出库单行剩余未拣量生成，可多次部分拣货. */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("wms_pick_task")
public class WmsPickTask extends BaseEntity {

    private Long waveId;

    private Long outboundNoteId;

    private Long outboundLineId;

    private Long warehouseId;

    private Long locationId;

    private Long itemId;

    private BigDecimal qty;

    private BigDecimal pickedQty;

    private String status;

    private LocalDateTime pickedAt;

    private Integer seqNo;
}
