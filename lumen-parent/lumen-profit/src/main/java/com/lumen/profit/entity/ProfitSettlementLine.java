package com.lumen.profit.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/** 分润结算明细行 (t_profit_settlement_line, 4.63). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_profit_settlement_line")
public class ProfitSettlementLine extends BaseEntity {

    private Long settlementId;

    private Long shareItemId;

    private Long snapshotId;

    private Long orderId;

    private String snapshotNo;

    private Long ruleId;

    private String partnerType;

    private Long partnerId;

    private BigDecimal shareBase;

    private BigDecimal shareRate;

    private BigDecimal shareAmount;

    private String currencyCode;
}
