package com.lumen.procurement.service;

import com.lumen.procurement.dto.QualityClaimDtos;

import java.math.BigDecimal;
import java.util.List;

/** 4.50 采购质量扣款与退换索赔服务. */
public interface QualityClaimService {

    List<QualityClaimDtos.View> list(Long tenantId, String status, Long supplierId);

    QualityClaimDtos.View get(Long tenantId, Long id);

    /** 按 (tenant, poId, sku) 幂等发起扣款单；仅质检差异行可发起。 */
    QualityClaimDtos.View create(Long tenantId, Long poId, String sku, BigDecimal penaltyRate,
                                 String reason, Long operatorId);

    QualityClaimDtos.View submit(Long tenantId, Long id, Long operatorId);

    QualityClaimDtos.View approve(Long tenantId, Long id, Long operatorId);

    QualityClaimDtos.View reject(Long tenantId, Long id, String reason, Long operatorId);

    /** APPROVED 且应付 PAID 时调 redFlush 核减应付，转 SETTLED。 */
    QualityClaimDtos.View settle(Long tenantId, Long id, Long operatorId);
}
