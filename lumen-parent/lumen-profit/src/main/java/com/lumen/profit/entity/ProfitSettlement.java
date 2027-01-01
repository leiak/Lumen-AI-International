package com.lumen.profit.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 分润结算单 (t_profit_settlement, 4.63). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_profit_settlement")
public class ProfitSettlement extends BaseEntity {

    private String settlementNo;

    private String partnerType;

    private Long partnerId;

    private Integer snapshotCount;

    private BigDecimal shareTotal;

    private String currencyCode;

    private String status;

    private LocalDateTime confirmedAt;

    private Long confirmedBy;

    private LocalDateTime paidAt;

    private String paymentRef;

    private String cancelReason;

    private String remark;

    private Long createdBy;
}
