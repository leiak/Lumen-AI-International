package com.lumen.quotation.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 询价单 (t_inquiry). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_inquiry")
public class Inquiry extends BaseEntity {
    private String inquiryNo;
    private String type;
    private Long customerId;
    private String contactName;
    private String contactPhone;
    private String source;
    private String originPort;
    private String destPort;
    private String tradeDirection;
    private String incoterms;
    private String serviceType;
    private LocalDate etd;
    private LocalDate eta;
    private LocalDate cargoReadyDate;
    private Integer transitDays;
    private BigDecimal totalQty;
    private BigDecimal totalWeightKg;
    private BigDecimal totalVolumeCbm;
    private Integer containerQty;
    private String containerType;
    private Boolean insuranceFlag;
    private Boolean customsFlag;
    private Boolean truckingFlag;
    private Boolean deliveryFlag;
    private Boolean warehouseFlag;
    private Boolean packingFlag;
    private String specialRequirement;
    private String inquiryStatus;
    private Long assignedSalesId;
    private LocalDateTime assignedAt;
    private Boolean urgentFlag;
    private LocalDateTime slaDueAt;
    private LocalDateTime respondedAt;
    private String slaStatus;
    private Long acceptedQuotationId;
    private Long convertedOrderId;
    private String remark;
}
