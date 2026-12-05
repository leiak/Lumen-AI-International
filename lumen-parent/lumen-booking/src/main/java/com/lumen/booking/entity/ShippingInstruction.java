package com.lumen.booking.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 补料 (t_shipping_instruction). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_shipping_instruction")
public class ShippingInstruction extends BaseEntity {
    private String siNo;
    private Long bookingId;
    private Long blId;
    private String siStatus;
    private LocalDateTime submitAt;
    private LocalDateTime confirmAt;
    private String rejectReason;
    private BigDecimal vgmWeightKg;
    private String vgmMethod;
    private String vgmCertNo;
    private String amsNo;
    private String ensNo;
    private String afrNo;
    private String isrNo;
    private Boolean isDangerous;
    private LocalDateTime siCompletedAt;
}
