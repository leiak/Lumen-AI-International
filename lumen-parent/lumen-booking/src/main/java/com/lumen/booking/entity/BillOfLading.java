package com.lumen.booking.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 提单 (t_bill_of_lading). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_bill_of_lading")
public class BillOfLading extends BaseEntity {
    private String blNo;
    private Long bookingId;
    private Long orderId;
    private String blType;
    private Long shipperId;
    private Long consigneeId;
    private Long notifyPartyId;
    private String blStatus;
    private String releaseType;
    private String freightTerm;
    private Integer isOriginalCount;
    private Boolean settlementConfirmed;
    private Long releaseAuthorizedBy;
    private LocalDate issueDate;
    private String issuePlace;
    private LocalDateTime releasedAt;
    private String releasedTo;
    private LocalDateTime telexReleaseAt;
    private BigDecimal blAmendFeeAmount;
    private String amendReason;
    private BigDecimal totalPkgs;
    private BigDecimal totalWeight;
    private BigDecimal totalVolume;
    private String marksAndNos;
    private String cargoDesc;
}
