package com.lumen.procurement.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/** 4.51 采购合同电子签凭据 (t_contract_signature). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_contract_signature")
public class ContractSignature extends BaseEntity {
    private Long contractId;
    private Long contractVersionId;
    private String signerRole;
    private String signerName;
    private String signatureRef;
    private String signedDigest;
    private LocalDateTime signedAt;
}
