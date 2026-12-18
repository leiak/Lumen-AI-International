package com.lumen.finance.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 供应商应付单 (t_payable)，4.43 供应商应付域.
 *
 * <p>与计费引擎的 {@code t_billing_accrual/t_billing_invoice}(direction=PAYABLE) 相互独立：
 * 本表是采购收货产生的供应商应付台账，按 {@code (tenant_id, po_id)} 幂等。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_payable")
public class SupplierPayable extends BaseEntity {

    private String payableNo;

    private Long poId;

    private Long supplierId;

    private BigDecimal amount;

    private String currencyCode;

    /** OPEN / APPROVED / PAID / CANCELLED */
    private String status;

    private LocalDateTime approvedAt;

    private LocalDateTime paidAt;

    private String cancelReason;

    private String remark;
}
