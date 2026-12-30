package com.lumen.profit.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 分润规则 (t_t_profit_share_rule). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_profit_share_rule")
public class ProfitShareRule extends BaseEntity {

    private String ruleName;

    private String partnerType;

    private Long partnerId;

    private BigDecimal shareRate;

    private String status;

    private String remark;
}
