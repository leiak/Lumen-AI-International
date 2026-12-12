package com.lumen.reverse.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 退货申请 (t_return_request). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_return_request")
public class ReturnRequest extends BaseEntity {
    private String returnNo;
    private String requestId;
    private Long customerId;
    private Long orderId;
    private String returnType;
    private String reason;
    private String reasonCode;
    private BigDecimal returnQty;
    private BigDecimal receivedValue;
    private String requestStatus;
    private Long approverId;
    private LocalDateTime decisionAt;
    private Long returnOrderId;
}
