package com.lumen.wms.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/** WMS 拣货波次（4.54）：PENDING → PICKING → COMPLETED / CANCELLED. */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("wms_pick_wave")
public class WmsPickWave extends BaseEntity {

    private String waveNo;

    private Long warehouseId;

    private String status;

    private Integer taskCount;

    private String remark;

    private LocalDateTime startedAt;

    private LocalDateTime completedAt;

    private LocalDateTime cancelledAt;
}
