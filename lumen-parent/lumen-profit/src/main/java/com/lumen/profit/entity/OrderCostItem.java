package com.lumen.profit.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 订单成本归集行 (t_t_order_cost_item). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_order_cost_item")
public class OrderCostItem extends BaseEntity {

    private String costNo;

    private Long orderId;

    private Long segmentId;

    private String costType;

    private BigDecimal amount;

    private String currencyCode;

    private BigDecimal exchangeRate;

    private BigDecimal baseAmount;

    private String remark;
}
