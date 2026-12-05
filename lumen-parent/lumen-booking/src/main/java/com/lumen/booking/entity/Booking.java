package com.lumen.booking.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 订舱单 (t_booking). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_booking")
public class Booking extends BaseEntity {
    private String bookingNo;
    private Long orderId;
    private Long carrierId;
    private String vesselName;
    private String voyageNo;
    private String originPort;
    private String destPort;
    private LocalDate etd;
    private LocalDate eta;
    private LocalDateTime cutOffAt;
    private LocalDateTime vgmCutOffAt;
    private LocalDateTime siCutOffAt;
    private LocalDateTime customsCutOffAt;
    private LocalDateTime dgrCutOffAt;
    private String bookingStatus;
    private String bookingChannel;
    private String bookingConfirmNo;
    private String contractNo;
    private String allocatedSpace;
    private BigDecimal spaceAllocatedQty;
    private String requestId;
    private Integer gatewayAttempts;
    private String lastGatewayError;
    private LocalDateTime cutoffFlaggedAt;
    private LocalDateTime vgmFlaggedAt;
    private LocalDateTime siFlaggedAt;
    private LocalDateTime customsFlaggedAt;
    private Long bookingBy;
    private String remark;
}
