package com.lumen.reverse.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/** 逆向物流单 (t_return_order). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_return_order")
public class ReturnOrder extends BaseEntity {
    private String returnOrderNo;
    private Long requestRef;
    private String originType;
    private Long fromWarehouseId;
    private Long toWarehouseId;
    private Long carrierId;
    private String returnOrderStatus;
    private BigDecimal returnFreight;
    private BigDecimal refundAmount;
}
