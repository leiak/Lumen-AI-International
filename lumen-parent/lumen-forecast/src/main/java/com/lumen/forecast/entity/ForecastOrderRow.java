package com.lumen.forecast.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 订单只读投影（4.55）：仅预测取数用，映射 lumen-order 拥有的 {@code t_order} 表.
 *
 * <p>lumen-forecast 不写 t_order，只按租户 + 创建时间窗读取未取消订单的货量（kg）.
 */
@Data
public class ForecastOrderRow {

    private Long customerId;

    private Long originPortId;

    private Long destPortId;

    private BigDecimal totalWeightKg;

    private LocalDateTime createdAt;
}
