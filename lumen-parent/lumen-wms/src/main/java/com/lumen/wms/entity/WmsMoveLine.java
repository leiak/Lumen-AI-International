package com.lumen.wms.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/** WMS 移库单行（4.54）：货品从 from 库位移到 to 库位. */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("wms_move_line")
public class WmsMoveLine extends BaseEntity {

    private Long moveId;

    private Integer lineNo;

    private Long itemId;

    private Long fromLocationId;

    private Long toLocationId;

    private BigDecimal qty;
}
