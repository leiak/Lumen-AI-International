package com.lumen.quotation.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 报价单 (t_quotation). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_quotation")
public class Quotation extends BaseEntity {
    private String quotationNo;
    private Long inquiryId;
    private Long customerId;
    private Long salesId;
    private String title;
    private Integer quotationVersion;
    private String type;
    private String originPort;
    private String destPort;
    private String tradeDirection;
    private String incoterms;
    private String serviceType;
    private LocalDate etd;
    private LocalDate eta;
    private String routing;
    private String containerType;
    private Integer containerQty;
    private BigDecimal subtotalAmount;
    private BigDecimal discountAmount;
    private BigDecimal totalAmount;
    private BigDecimal costTotal;
    private BigDecimal grossProfit;
    private BigDecimal grossMarginPct;
    private String currencyCode;
    private Integer validDays;
    private LocalDateTime validUntil;
    private BigDecimal lockedFxRate;
    private LocalDate lockRateDate;
    private String fxFrom;
    private String fxTo;
    private LocalDateTime priceLockedAt;
    private String rateSource;
    private String approvalStatus;
    private Long approvedBy;
    private LocalDateTime approvedAt;
    private String approvalRejectReason;
    private String quotationStatus;
    private LocalDateTime submittedAt;
    private LocalDateTime sentAt;
    private LocalDateTime viewedAt;
    private LocalDateTime acceptedAt;
    private LocalDateTime rejectedAt;
    private LocalDateTime expiresAt;
    private LocalDateTime convertedAt;
    private Long convertedOrderId;
    /** 4.13 遗留收口：send 时占用的授信额；撤回/过期释放，转委托固化. */
    private BigDecimal creditHoldAmount;
    /** 4.13 遗留收口：未锁定报价的试算汇率（send 后以 locked_fx_rate 为准）. */
    private BigDecimal quoteFxRate;
}
