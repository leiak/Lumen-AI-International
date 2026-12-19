package com.lumen.finance.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.extension.state.StateMachineException;
import com.lumen.finance.dto.PayableReversalDtos;
import com.lumen.finance.entity.PayableReversal;
import com.lumen.finance.entity.SupplierPayable;
import com.lumen.finance.event.PayableEvent;
import com.lumen.finance.exception.FinanceErrorCode;
import com.lumen.finance.exception.FinanceException;
import com.lumen.finance.mapper.PayableReversalMapper;
import com.lumen.finance.mapper.SupplierPayableMapper;
import com.lumen.finance.service.PayableReversalService;
import com.lumen.numbering.service.NumberGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/** 4.46 应付冲销/红冲实现（状态机 / 流水 / 原单更新 / 事件同事务）。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PayableReversalServiceImpl implements PayableReversalService {

    private static final String SM = "SUPPLIER_PAYABLE";
    private static final String PAID = "PAID";
    private static final String REVERSED = "REVERSED";
    private static final String REVERSE = "REVERSE";
    private static final String RED = "RED";

    private final PayableReversalMapper reversalMapper;
    private final SupplierPayableMapper payableMapper;
    private final NumberGenerator numberGenerator;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;

    @Override
    @Transactional
    public PayableReversalDtos.View reverse(Long tenantId, Long payableId, String reason, Long operatorId) {
        // 幂等优先：整单冲销后原单为 REVERSED，先查流水再校验状态，避免重复调用被状态前置拦截
        List<PayableReversal> reversals = findByPayable(tenantId, payableId, REVERSE);
        if (!reversals.isEmpty()) {
            log.info("reverse: 已整单冲销，幂等返回 tenant={} payableId={} reversalId={}",
                    tenantId, payableId, reversals.get(0).getId());
            return toView(reversals.get(0));
        }
        SupplierPayable payable = requirePaid(tenantId, payableId);
        // 已红冲部分先扣减：整单冲销只冲剩余，保证累计不超过原单金额
        BigDecimal used = findByPayable(tenantId, payableId, RED).stream()
                .map(PayableReversal::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal remaining = payable.getAmount().subtract(used);
        if (remaining.signum() <= 0) {
            throw new FinanceException(FinanceErrorCode.PAYABLE_ALREADY_REVERSED,
                    "已红冲金额达到原单金额，无需再整单冲销");
        }
        assertTransition(PAID, REVERSED);
        PayableReversal row = newRow(tenantId, payable, REVERSE, remaining, reason, operatorId);
        reversalMapper.insert(row);
        payable.setStatus(REVERSED);
        payableMapper.updateById(payable);
        publish(payable, PayableEvent.AP_REVERSED, reason);
        log.info("reverse: payableId={} amount={} operator={}", payableId, payable.getAmount(), operatorId);
        return toView(row);
    }

    @Override
    @Transactional
    public PayableReversalDtos.View redFlush(Long tenantId, Long payableId, BigDecimal amount,
                                             String reason, Long operatorId) {
        SupplierPayable payable = requirePaid(tenantId, payableId);
        if (amount == null || amount.signum() <= 0) {
            throw new FinanceException(FinanceErrorCode.REVERSAL_AMOUNT_INVALID);
        }
        BigDecimal used = findByPayable(tenantId, payableId, null).stream()
                .map(PayableReversal::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (used.add(amount).compareTo(payable.getAmount()) > 0) {
            throw new FinanceException(FinanceErrorCode.REVERSAL_EXCEEDS_ORIGINAL,
                    "累计冲销/红冲 " + used.add(amount) + " 超过原应付金额 " + payable.getAmount());
        }
        PayableReversal row = newRow(tenantId, payable, RED, amount, reason, operatorId);
        reversalMapper.insert(row);
        publish(payable, PayableEvent.AP_RED_FLUSHED, reason);
        log.info("redFlush: payableId={} amount={} operator={}", payableId, amount, operatorId);
        return toView(row);
    }

    @Override
    public List<PayableReversalDtos.View> list(Long tenantId, Long payableId) {
        return reversalMapper.selectList(new LambdaQueryWrapper<PayableReversal>()
                        .eq(PayableReversal::getTenantId, tenantId)
                        .eq(payableId != null, PayableReversal::getSourcePayableId, payableId)
                        .orderByDesc(PayableReversal::getId))
                .stream().map(PayableReversalServiceImpl::toView).toList();
    }

    // ---------- helpers ----------

    private SupplierPayable requirePaid(Long tenantId, Long payableId) {
        SupplierPayable p = payableMapper.selectById(payableId);
        if (p == null || !tenantId.equals(p.getTenantId())) {
            throw new FinanceException(FinanceErrorCode.PAYABLE_NOT_FOUND);
        }
        if (!PAID.equals(p.getStatus())) {
            throw new FinanceException(FinanceErrorCode.PAYABLE_STATE_INVALID,
                    "仅 PAID 应付单可冲销/红冲，当前=" + p.getStatus());
        }
        return p;
    }

    private List<PayableReversal> findByPayable(Long tenantId, Long payableId, String direction) {
        return reversalMapper.selectList(new LambdaQueryWrapper<PayableReversal>()
                .eq(PayableReversal::getTenantId, tenantId)
                .eq(PayableReversal::getSourcePayableId, payableId)
                .eq(direction != null, PayableReversal::getDirection, direction));
    }

    private PayableReversal newRow(Long tenantId, SupplierPayable payable, String direction,
                                   BigDecimal amount, String reason, Long operatorId) {
        PayableReversal row = new PayableReversal();
        row.setTenantId(tenantId);
        row.setReversalNo(numberGenerator.generate("PRV"));
        row.setSourcePayableId(payable.getId());
        row.setDirection(direction);
        row.setAmount(amount);
        row.setCurrencyCode(payable.getCurrencyCode());
        row.setReason(reason == null ? null : (reason.length() > 255 ? reason.substring(0, 255) : reason));
        row.setOperatorId(operatorId);
        return row;
    }

    private void assertTransition(String from, String to) {
        try {
            stateMachineEngine.assertTransition(SM, from, to);
        } catch (StateMachineException e) {
            throw new FinanceException(FinanceErrorCode.PAYABLE_STATE_INVALID,
                    "状态机 [" + SM + "] 不允许 " + from + " → " + to + "：" + e.getMessage());
        }
    }

    private void publish(SupplierPayable payable, String eventType, String reason) {
        eventBus.publish(PayableEvent.of(eventType, payable.getTenantId(), payable.getId(),
                payable.getPayableNo(), payable.getStatus(), payable.getAmount(),
                payable.getCurrencyCode(), reason));
    }

    private static PayableReversalDtos.View toView(PayableReversal r) {
        return new PayableReversalDtos.View(r.getId(), r.getReversalNo(), r.getSourcePayableId(),
                r.getDirection(), r.getAmount(), r.getCurrencyCode(), r.getReason(),
                r.getOperatorId(), r.getCreatedAt());
    }
}
