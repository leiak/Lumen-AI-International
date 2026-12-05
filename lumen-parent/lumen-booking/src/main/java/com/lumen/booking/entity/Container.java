package com.lumen.booking.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 集装箱动态 (t_container). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_container")
public class Container extends BaseEntity {
    private String containerNo;
    private Long bookingId;
    private Long blId;
    private String containerTypeCode;
    private String sealNo;
    private String sealStatus;
    private Long carrierId;
    private String vesselName;
    private String voyageNo;
    private LocalDate etd;
    private LocalDate eta;
    private LocalDate atd;
    private LocalDate ata;
    private String currentStatus;
    private LocalDateTime gateInAt;
    private LocalDateTime gateOutAt;
    private LocalDateTime loadedAt;
    private LocalDateTime dischargedAt;
    private Long pickupAddressId;
    private Long deliveryAddressId;
}
