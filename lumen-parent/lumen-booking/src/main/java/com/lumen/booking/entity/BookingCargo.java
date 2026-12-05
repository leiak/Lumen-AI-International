package com.lumen.booking.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/** 订舱货物/柜明细 (t_booking_cargo). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_booking_cargo")
public class BookingCargo extends BaseEntity {
    private Long bookingId;
    private String containerNo;
    private String sealNo;
    private String containerTypeCode;
    private BigDecimal qty;
    private BigDecimal weightKg;
    private BigDecimal volumeCbm;
    private String marks;
    private String cargoDesc;
    private Boolean isDangerous;
    private String unNo;
    private String dgrNo;
    private Long pickupAddressId;
    private Long deliveryAddressId;
}
