package com.lumen.profit.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 委托单利润快照（批次） (t_t_order_profit_snapshot). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_order_profit_snapshot")
public class ProfitSnapshot extends BaseEntity {

    private String snapshotNo;

    private Long orderId;

    private Integer snapshotVersion;

    private String basis;

    private String status;

    private BigDecimal revenueAmount;

    private BigDecimal costAmount;

    private BigDecimal grossProfit;

    private BigDecimal grossMarginPct;

    private BigDecimal shareTotal;

    private String currencyCode;

    private BigDecimal fxRate;

    private String basisDetail;

    private String failReason;

    private LocalDateTime computedAt;

    private String remark;
}
