package com.lumen.quotation.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.quotation.QuotationErrorCode;
import com.lumen.quotation.QuotationException;
import com.lumen.quotation.entity.Quotation;
import com.lumen.quotation.event.QuotationEvent;
import com.lumen.quotation.mapper.QuotationMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 过期状态写入器（独立事务）.
 *
 * <p>客户采纳过期报价时，service 先要把报价改成 EXPIRED 并落 outbox，再抛 410。
 * 如果这两件事在同一个事务里，抛异常会把 EXPIRED 回滚掉 —— 前端拿到 410，
 * 库里却还是 SENT，下次再点还是同样结果，永远转不出去。故过期写入单独开
 * {@link Propagation#REQUIRES_NEW} 事务先提交，再让外层抛 410。
 */
@Component
@RequiredArgsConstructor
public class QuotationExpiryWriter {
    private final QuotationMapper quotationMapper;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;
    private final CustomerCreditService creditService;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void expire(Long tenantId, Long quotationId) {
        Quotation row = quotationMapper.selectById(quotationId);
        if (row == null || !Objects.equals(row.getTenantId(), tenantId)) {
            throw new QuotationException(QuotationErrorCode.QUOTATION_NOT_FOUND);
        }
        String from = row.getQuotationStatus();
        if (!"SENT".equals(from) && !"VIEWED".equals(from)) {
            throw new QuotationException(QuotationErrorCode.STATE_TRANSITION_INVALID);
        }
        if (!stateMachineEngine.allowedNext("QUOTATION", from).contains("EXPIRED")) {
            throw new QuotationException(QuotationErrorCode.STATE_TRANSITION_INVALID);
        }
        row.setQuotationStatus("EXPIRED");
        row.setExpiresAt(LocalDateTime.now());
        int updated = quotationMapper.update(row, new LambdaUpdateWrapper<Quotation>()
            .eq(Quotation::getId, quotationId)
            .eq(Quotation::getQuotationStatus, from));
        if (updated == 0) {
            throw new QuotationException(QuotationErrorCode.STATE_TRANSITION_INVALID, "并发冲突");
        }
        if (row.getCreditHoldAmount() != null && row.getCreditHoldAmount().signum() > 0
            && row.getCustomerId() != null) {
            creditService.release(tenantId, row.getCustomerId(), row.getCreditHoldAmount());
        }
        eventBus.publish(QuotationEvent.of(QuotationEvent.EXPIRED, tenantId, quotationId,
            row.getInquiryId(), row.getCustomerId(), "过期采纳"));
    }
}
