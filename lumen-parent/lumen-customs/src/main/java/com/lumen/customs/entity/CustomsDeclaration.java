package com.lumen.customs.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 报关单 (t_customs_declaration). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_customs_declaration")
public class CustomsDeclaration extends BaseEntity {
    private String declarationNo;
    private String customsNo;
    private Long orderId;
    private Long bookingId;
    private String blNo;
    private String declarationType;
    private String tradeMode;
    private String transportMode;
    private String originCountry;
    private String destCountry;
    private Long declCompanyId;
    private Long consignorId;
    private Long consigneeId;
    private BigDecimal totalDeclValue;
    private BigDecimal totalTax;
    private String currencyCode;
    private BigDecimal exchangeRate;
    private String declarationStatus;
    private LocalDateTime declareAt;
    private LocalDateTime releaseAt;
    private Boolean inspectionRequired;
    private String inspectionResult;
    private String docStatus;
    private String preclassifyHsCode;
    private String preclassifyResult;
    private Boolean complianceChecked;
    private String complianceResult;
    private String requestId;
    private Integer gatewayAttempts;
    private String lastGatewayError;
    private String remark;
}
