package com.lumen.procurement.service;

import com.lumen.procurement.dto.ContractVersionDtos;
import com.lumen.procurement.dto.ProcurementDtos;

import java.util.List;

/** 4.51 采购合同电子签与版本化服务. */
public interface ContractVersionService {

    /** 创建合同并生成 v1 DRAFT 版本快照. */
    ContractVersionDtos.View init(Long tenantId, ProcurementDtos.CreateContractRequest req, Long operatorId);

    /** 基于当前 ACTIVE 版本发起变更，生成 v(n+1) DRAFT 版本. */
    ContractVersionDtos.View amend(Long tenantId, Long contractId,
                                   ContractVersionDtos.AmendRequest req, Long operatorId);

    /** DRAFT → SIGNING. */
    ContractVersionDtos.View submit(Long tenantId, Long versionId, Long operatorId);

    /** 登记签署（BUYER + SUPPLIER 双签），摘要一致且双签齐备 → SIGNED. */
    ContractVersionDtos.View sign(Long tenantId, Long versionId,
                                  ContractVersionDtos.SignRequest req, Long operatorId);

    /** SIGNED → ACTIVE，同步合同主表快照并替代旧生效版本. */
    ContractVersionDtos.View activate(Long tenantId, Long versionId, Long operatorId);

    /** DRAFT/SIGNING/SIGNED → VOID. */
    ContractVersionDtos.View voidVersion(Long tenantId, Long versionId, Long operatorId);

    List<ContractVersionDtos.View> list(Long tenantId, Long contractId, String status);

    ContractVersionDtos.View get(Long tenantId, Long versionId);

    List<ContractVersionDtos.SignatureView> signatures(Long tenantId, Long versionId);

    ContractVersionDtos.DigestView digest(Long tenantId, Long versionId);

    /** PR→PO 转单守卫：版本化合同须有 ACTIVE 版本且双签摘要匹配；存量无版本合同放行. */
    void assertActiveSigned(Long tenantId, Long contractId);
}
