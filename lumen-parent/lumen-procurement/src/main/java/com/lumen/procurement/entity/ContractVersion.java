package com.lumen.procurement.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 4.51 采购合同版本快照 (t_contract_version). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_contract_version")
public class ContractVersion extends BaseEntity {
    private Long contractId;
    private Integer versionNo;
    private BigDecimal contractAmount;
    private String currencyCode;
    private LocalDate validFrom;
    private LocalDate validTo;
    private String terms;
    private String changeReason;
    private String status;
    private String signingDigest;
    private LocalDateTime signedAt;
    private LocalDateTime activatedAt;
}
