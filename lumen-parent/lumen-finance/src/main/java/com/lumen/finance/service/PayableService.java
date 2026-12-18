package com.lumen.finance.service;

import com.lumen.finance.dto.PayableDtos;

import java.math.BigDecimal;
import java.util.List;

/**
 * 供应商应付单服务 (Iteration 4.43).
 *
 * <p>生命周期：采购订单全部到货时 {@code PayablePort} 适配器调用
 * {@link #createFromPurchase} 生成 {@code OPEN} 应付单；财务人工确认
 * ({@link #approve}) → 付款核销 ({@link #pay})；未付款前可取消 ({@link #cancel})。
 *
 * <p>状态机：{@code SUPPLIER_PAYABLE}（V57 seed）—
 * OPEN→APPROVED / OPEN→CANCELLED / APPROVED→PAID / APPROVED→CANCELLED。
 */
public interface PayableService {

    /** 列表（tenant 隔离；status / supplierId 可选过滤），按 id desc。 */
    List<PayableDtos.View> list(Long tenantId, String status, Long supplierId);

    /** 按 tenant + id 取单条，缺失或跨租户 → PAYABLE_NOT_FOUND。 */
    PayableDtos.View get(Long tenantId, Long id);

    /**
     * 采购收货生成应付单（按 (tenant, poId) 幂等）。
     *
     * @param amount 应付金额（>= 0，null / 负值 → PAYABLE_AMOUNT_INVALID）
     * @param currencyCode 币种（空默认 CNY）
     */
    PayableDtos.View createFromPurchase(Long tenantId, Long poId, Long supplierId,
                                        BigDecimal amount, String currencyCode);

    /** 财务确认：OPEN → APPROVED。 */
    PayableDtos.View approve(Long tenantId, Long id, Long operatorId);

    /** 付款核销：APPROVED → PAID。 */
    PayableDtos.View pay(Long tenantId, Long id, Long operatorId);

    /** 取消：OPEN / APPROVED → CANCELLED，写 cancelReason。 */
    PayableDtos.View cancel(Long tenantId, Long id, String reason, Long operatorId);
}
