package com.lumen.wms.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/** WMS 盘点单行（4.54）：账面快照数 book_qty、实盘数 actual_qty、差异 diff_qty = actual - book. */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("wms_stock_count_line")
public class WmsStockCountLine extends BaseEntity {

    private Long countId;

    private Integer lineNo;

    private Long locationId;

    private Long itemId;

    private BigDecimal bookQty;

    private BigDecimal actualQty;

    private BigDecimal diffQty;

    private String remark;
}
