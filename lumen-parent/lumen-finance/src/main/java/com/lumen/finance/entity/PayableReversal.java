package com.lumen.finance.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 应付冲销/红冲流水（4.46，V59）。独立于 t_payable，不污染 AP 编号与 uk_payable_po。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("t_payable_reversal")
public class PayableReversal {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String reversalNo;
    private Long sourcePayableId;
    /** REVERSE 整单冲销（原单 PAID → REVERSED）/ RED 部分红冲（原单保持 PAID）。 */
    private String direction;
    private BigDecimal amount;
    private String currencyCode;
    private String reason;
    private Long operatorId;
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
    @TableLogic
    private Integer deleted;
    @Version
    private Integer version;
}
