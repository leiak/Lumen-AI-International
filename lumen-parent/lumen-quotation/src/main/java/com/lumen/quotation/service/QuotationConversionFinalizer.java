package com.lumen.quotation.service;

import com.lumen.quotation.QuotationErrorCode;
import com.lumen.quotation.QuotationException;
import com.lumen.quotation.entity.Quotation;
import com.lumen.quotation.mapper.QuotationMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

/**
 * 转委托收尾：授信固化 + 回填 converted_order_id 放在同一个事务里。
 *
 * <p>拆成两个独立事务会出现「额度已固化但幂等键未回填」或反过来，
 * 下游重试时无法判断该补哪一步。
 */
@Component
@RequiredArgsConstructor
public class QuotationConversionFinalizer {
    private final QuotationMapper quotationMapper;
    private final CustomerCreditService creditService;
    private final QuotationService quotationService;

    @Transactional
    public void finalize(Long tenantId, Long quotationId, Long orderId) {
        Quotation row = quotationMapper.selectById(quotationId);
        if (row == null || !Objects.equals(row.getTenantId(), tenantId)) {
            throw new QuotationException(QuotationErrorCode.QUOTATION_NOT_FOUND);
        }
        if (row.getConvertedOrderId() != null) {
            return;
        }
        if (creditService.isEnabled() && row.getCustomerId() != null) {
            creditService.capture(tenantId, row.getCustomerId(), row.getCreditHoldAmount());
        }
        quotationService.markConverted(tenantId, quotationId, orderId);
    }
}
