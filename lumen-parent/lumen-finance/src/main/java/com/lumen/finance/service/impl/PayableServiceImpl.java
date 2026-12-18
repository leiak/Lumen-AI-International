package com.lumen.finance.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.extension.state.StateMachineException;
import com.lumen.finance.dto.PayableDtos;
import com.lumen.finance.entity.SupplierPayable;
import com.lumen.finance.event.PayableEvent;
import com.lumen.finance.exception.FinanceErrorCode;
import com.lumen.finance.exception.FinanceException;
import com.lumen.finance.mapper.SupplierPayableMapper;
import com.lumen.finance.service.PayableService;
import com.lumen.numbering.service.NumberGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 供应商应付单服务实现 (Iteration 4.43).
 *
 * <p>事务边界：状态动作各自单一 {@code @Transactional}，状态机校验 / 更新 / 事件发布同事务；
 * 并发状态竞争由 {@code @Version} 乐观锁（updateById 返回 0 不影响状态机前置校验结果时，
 * 由 MyBatis-Plus 抛 OptimisticLockingFailureException）兜底。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PayableServiceImpl implements PayableService {

    private static final String SM = "SUPPLIER_PAYABLE";
    private static final String STATUS_OPEN = "OPEN";
    private static final String STATUS_APPROVED = "APPROVED";
    private static final String STATUS_PAID = "PAID";
    private static final String STATUS_CANCELLED = "CANCELLED";

    private final SupplierPayableMapper mapper;
    private final NumberGenerator numberGenerator;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;

    @Override
    public List<PayableDtos.View> list(Long tenantId, String status, Long supplierId) {
        return mapper.selectList(new LambdaQueryWrapper<SupplierPayable>()
                        .eq(SupplierPayable::getTenantId, tenantId)
                        .eq(status != null && !status.isBlank(), SupplierPayable::getStatus, status)
                        .eq(supplierId != null, SupplierPayable::getSupplierId, supplierId)
                        .orderByDesc(SupplierPayable::getId))
                .stream().map(PayableServiceImpl::toView).toList();
    }

    @Override
    public PayableDtos.View get(Long tenantId, Long id) {
        return toView(require(tenantId, id));
    }

    @Override
    @Transactional
    public PayableDtos.View createFromPurchase(Long tenantId, Long poId, Long supplierId,
                                               BigDecimal amount, String currencyCode) {
        if (poId == null) {
            throw new FinanceException(FinanceErrorCode.BAD_REQUEST, "poId 不能为空");
        }
        if (amount == null || amount.signum() < 0) {
            throw new FinanceException(FinanceErrorCode.PAYABLE_AMOUNT_INVALID);
        }
        SupplierPayable existing = findByPo(tenantId, poId);
        if (existing != null) {
            log.info("createFromPurchase: 应付单已存在，幂等返回 tenant={} poId={} payableId={}",
                    tenantId, poId, existing.getId());
            return toView(existing);
        }
        SupplierPayable row = new SupplierPayable();
        row.setTenantId(tenantId);
        row.setPoId(poId);
        row.setSupplierId(supplierId);
        row.setPayableNo(numberGenerator.generate("AP"));
        row.setAmount(amount);
        row.setCurrencyCode(currencyCode == null || currencyCode.isBlank() ? "CNY" : currencyCode.trim());
        row.setStatus(STATUS_OPEN);
        try {
            mapper.insert(row);
        } catch (DuplicateKeyException dup) {
            // 并发/重放：uk_payable_po 或 uk_payable_no 命中 → 回查已有应付单
            SupplierPayable again = findByPo(tenantId, poId);
            if (again != null) {
                log.info("createFromPurchase: 并发创建命中唯一键，回查复用 tenant={} poId={} payableId={}",
                        tenantId, poId, again.getId());
                return toView(again);
            }
            throw dup;
        }
        publish(row, PayableEvent.AP_CREATED, null);
        log.info("createFromPurchase: 生成应付单 tenant={} poId={} payableId={} payableNo={} amount={} {}",
                tenantId, poId, row.getId(), row.getPayableNo(), row.getAmount(), row.getCurrencyCode());
        return toView(row);
    }

    @Override
    @Transactional
    public PayableDtos.View approve(Long tenantId, Long id, Long operatorId) {
        SupplierPayable row = require(tenantId, id);
        requireStatus(row, STATUS_OPEN);
        assertTransition(STATUS_OPEN, STATUS_APPROVED);
        row.setStatus(STATUS_APPROVED);
        row.setApprovedAt(LocalDateTime.now());
        mapper.updateById(row);
        publish(row, PayableEvent.AP_APPROVED, null);
        log.info("approve: payableId={} operator={}", id, operatorId == null ? "system" : operatorId);
        return toView(row);
    }

    @Override
    @Transactional
    public PayableDtos.View pay(Long tenantId, Long id, Long operatorId) {
        SupplierPayable row = require(tenantId, id);
        requireStatus(row, STATUS_APPROVED);
        assertTransition(STATUS_APPROVED, STATUS_PAID);
        row.setStatus(STATUS_PAID);
        row.setPaidAt(LocalDateTime.now());
        mapper.updateById(row);
        publish(row, PayableEvent.AP_PAID, null);
        log.info("pay: payableId={} operator={}", id, operatorId == null ? "system" : operatorId);
        return toView(row);
    }

    @Override
    @Transactional
    public PayableDtos.View cancel(Long tenantId, Long id, String reason, Long operatorId) {
        SupplierPayable row = require(tenantId, id);
        if (!STATUS_OPEN.equals(row.getStatus()) && !STATUS_APPROVED.equals(row.getStatus())) {
            throw new FinanceException(FinanceErrorCode.PAYABLE_STATE_INVALID,
                    "仅 OPEN/APPROVED 应付单可取消，当前=" + row.getStatus());
        }
        assertTransition(row.getStatus(), STATUS_CANCELLED);
        String cancelReason = reason == null ? null : truncate(reason, 255);
        row.setStatus(STATUS_CANCELLED);
        row.setCancelReason(cancelReason);
        mapper.updateById(row);
        publish(row, PayableEvent.AP_CANCELLED, cancelReason);
        log.info("cancel: payableId={} reason='{}' operator={}", id, cancelReason,
                operatorId == null ? "system" : operatorId);
        return toView(row);
    }

    // ---------- helpers ----------

    private SupplierPayable require(Long tenantId, Long id) {
        SupplierPayable row = mapper.selectById(id);
        if (row == null || !tenantId.equals(row.getTenantId())) {
            throw new FinanceException(FinanceErrorCode.PAYABLE_NOT_FOUND);
        }
        return row;
    }

    private SupplierPayable findByPo(Long tenantId, Long poId) {
        return mapper.selectOne(new LambdaQueryWrapper<SupplierPayable>()
                .eq(SupplierPayable::getTenantId, tenantId)
                .eq(SupplierPayable::getPoId, poId)
                .last("LIMIT 1"));
    }

    private static void requireStatus(SupplierPayable row, String expected) {
        if (!expected.equals(row.getStatus())) {
            throw new FinanceException(FinanceErrorCode.PAYABLE_STATE_INVALID,
                    "应付单状态不允许该操作：期望=" + expected + "，当前=" + row.getStatus());
        }
    }

    private void assertTransition(String from, String to) {
        try {
            stateMachineEngine.assertTransition(SM, from, to);
        } catch (StateMachineException e) {
            throw new FinanceException(FinanceErrorCode.PAYABLE_STATE_INVALID,
                    "状态机 [" + SM + "] 不允许 " + from + " → " + to + "：" + e.getMessage());
        }
    }

    private void publish(SupplierPayable row, String eventType, String reason) {
        eventBus.publish(PayableEvent.of(eventType, row.getTenantId(), row.getId(), row.getPayableNo(),
                row.getStatus(), row.getAmount(), row.getCurrencyCode(), reason));
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static PayableDtos.View toView(SupplierPayable p) {
        if (p == null) return null;
        return new PayableDtos.View(
                p.getId(),
                p.getPayableNo(),
                p.getPoId(),
                p.getSupplierId(),
                p.getAmount(),
                p.getCurrencyCode(),
                p.getStatus(),
                p.getApprovedAt(),
                p.getPaidAt(),
                p.getCancelReason(),
                p.getRemark(),
                p.getCreatedAt());
    }
}
