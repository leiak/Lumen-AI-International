package com.lumen.bootstrap.adapter;

import com.lumen.common.tenant.TenantContext;
import com.lumen.finance.dto.PayableDtos;
import com.lumen.finance.service.PayableService;
import com.lumen.procurement.entity.PurchaseOrder;
import com.lumen.procurement.mapper.PurchaseOrderMapper;
import com.lumen.procurement.service.PayablePort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * 4.43 — 采购应付端口真实实现：采购订单全部到货时写财务供应商应付台账 {@code t_payable}.
 *
 * <p>与 {@code LoggingPayablePort} 的关系：两者同为 {@code PayablePort} bean，本类标
 * {@link Primary} 在 bootstrap（全模块装配）覆盖日志桩；采购模块单测（不加载 bootstrap）
 * 仍走日志桩，既有 4.20 单测不受影响。
 *
 * <p>幂等：按 {@code (tenantId, poId)} 幂等，由 {@code PayableService.createFromPurchase}
 * 的先查后插 + {@code uk_payable_po} 唯一键保证；重复调用不产生第二张应付、不重发事件。
 *
 * <p>事务：由 {@code PurchaseOrderServiceImpl.receive} 的 {@code @Transactional} 包裹，
 * 与采购收货同事务提交/回滚。
 */
@Component
@Primary
@RequiredArgsConstructor
@Slf4j
public class FinancePayableAdapter implements PayablePort {

    private final PayableService payableService;
    private final PurchaseOrderMapper purchaseOrderMapper;

    @Override
    public void accrue(Long tenantId, Long poId, BigDecimal amount, String currencyCode) {
        Long prev = TenantContext.get();
        try {
            TenantContext.set(tenantId);
            PurchaseOrder po = purchaseOrderMapper.selectById(poId);
            if (po == null) {
                log.warn("采购应付接线跳过：采购订单不存在 tenantId={}, poId={}", tenantId, poId);
                return;
            }
            PayableDtos.View view = payableService.createFromPurchase(
                    tenantId, poId, po.getSupplierId(), amount, currencyCode);
            log.info("采购应付接线完成 tenantId={}, poId={}, payableId={}, payableNo={}, status={}",
                    tenantId, poId, view.id(), view.payableNo(), view.status());
        } finally {
            restoreTenant(prev);
        }
    }

    private static void restoreTenant(Long prev) {
        if (prev == null) {
            TenantContext.clear();
        } else {
            TenantContext.set(prev);
        }
    }
}
