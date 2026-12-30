package com.lumen.profit.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 分润明细 (t_t_profit_share_item). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_profit_share_item")
public class ProfitShareItem extends BaseEntity {

    private Long snapshotId;

    private Long ruleId;

    private String partnerType;

    private Long partnerId;

    private BigDecimal shareBase;

    private BigDecimal shareRate;

    private BigDecimal shareAmount;
}
