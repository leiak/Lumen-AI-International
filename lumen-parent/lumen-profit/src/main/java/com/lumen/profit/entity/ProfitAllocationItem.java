package com.lumen.profit.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 段级成本分摊明细 (t_t_profit_allocation_item). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_profit_allocation_item")
public class ProfitAllocationItem extends BaseEntity {

    private Long snapshotId;

    private Long segmentId;

    private String segmentNoLabel;

    private String segmentMode;

    private BigDecimal basisValue;

    private BigDecimal ratio;

    private BigDecimal revenueAllocated;

    private BigDecimal directCost;

    private BigDecimal sharedCost;

    private BigDecimal costAllocated;

    private BigDecimal grossProfit;
}
