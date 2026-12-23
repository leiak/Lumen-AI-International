package com.lumen.procurement.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.lumen.common.error.BizException;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.extension.state.StateMachineException;
import com.lumen.finance.exception.FinanceErrorCode;
import com.lumen.finance.exception.FinanceException;
import com.lumen.finance.service.PayableReversalService;
import com.lumen.finance.service.PayableService;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.procurement.ProcurementErrorCode;
import com.lumen.procurement.ProcurementException;
import com.lumen.procurement.dto.QualityClaimDtos;
import com.lumen.procurement.entity.PurchaseOrder;
import com.lumen.procurement.entity.PurchaseOrderItem;
import com.lumen.procurement.entity.QualityClaim;
import com.lumen.procurement.event.ProcurementEvent;
import com.lumen.procurement.mapper.PurchaseOrderItemMapper;
import com.lumen.procurement.mapper.PurchaseOrderMapper;
import com.lumen.procurement.mapper.QualityClaimMapper;
import com.lumen.procurement.service.QualityClaimService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/** 4.50 质量扣款服务实现（联动 4.43 应付 / 4.46 部分红冲）. */
@Slf4j
@Service
@RequiredArgsConstructor
public class QualityClaimServiceImpl implements QualityClaimService {

    private static final String SM = "QUALITY_CLAIM";
    private static final String DRAFT = "DRAFT";
    private static final String SUBMITTED = "SUBMITTED";
    private static final String APPROVED = "APPROVED";
    private static final String SETTLED = "SETTLED";
    private static final String REJECTED = "REJECTED";
    private static final Set<String> ELIGIBLE_QUALITY = Set.of("UNQUALIFIED", "REPLACE");

    private final QualityClaimMapper mapper;
    private final PurchaseOrderMapper poMapper;
    private final PurchaseOrderItemMapper itemMapper;
    private final PayableService payableService;
    private final PayableReversalService reversalService;
    private final NumberGenerator numberGenerator;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;

    @Override
    public List<QualityClaimDtos.View> list(Long tenantId, String status, Long supplierId) {
        return mapper.selectList(new LambdaQueryWrapper<QualityClaim>()
                        .eq(QualityClaim::getTenantId, tenantId)
                        .eq(status != null && !status.isBlank(), QualityClaim::getStatus, status)
                        .eq(supplierId != null, QualityClaim::getSupplierId, supplierId)
                        .orderByDesc(QualityClaim::getId))
                .stream().map(QualityClaimServiceImpl::toView).toList();
    }

    @Override
    public QualityClaimDtos.View get(Long tenantId, Long id) {
        return toView(require(tenantId, id));
    }

    @Override
    @Transactional
    public QualityClaimDtos.View create(Long tenantId, Long poId, String sku, BigDecimal penaltyRate,
                                        String reason, Long operatorId) {
        if (penaltyRate == null || penaltyRate.signum() <= 0 || penaltyRate.compareTo(BigDecimal.ONE) > 0) {
            throw new ProcurementException(ProcurementErrorCode.QUALITY_CLAIM_PENALTY_INVALID);
        }
        QualityClaim existing = findByPoSku(tenantId, poId, sku);
        if (existing != null) {
            log.info("quality claim: 已存在，幂等返回 tenant={} poId={} sku={} id={}", tenantId, poId, sku, existing.getId());
            return toView(existing);
        }

        PurchaseOrder po = poMapper.selectById(poId);
        if (po == null || !tenantId.equals(po.getTenantId())) {
            throw new ProcurementException(ProcurementErrorCode.ORDER_NOT_FOUND);
        }
        PurchaseOrderItem item = itemMapper.selectList(new LambdaQueryWrapper<PurchaseOrderItem>()
                        .eq(PurchaseOrderItem::getPoId, poId)
                        .eq(PurchaseOrderItem::getSku, sku)
                        .last("LIMIT 1"))
                .stream().findFirst()
                .orElseThrow(() -> new ProcurementException(ProcurementErrorCode.PARAM_INVALID, "未知 SKU: " + sku));
        if (!ELIGIBLE_QUALITY.contains(item.getQualityStatus())) {
            throw new ProcurementException(ProcurementErrorCode.QUALITY_CLAIM_NOT_ELIGIBLE,
                    "质检状态 " + item.getQualityStatus() + " 不可发起质量扣款");
        }
        BigDecimal qty = item.getReceivedQty() == null ? BigDecimal.ZERO : item.getReceivedQty();
        BigDecimal price = item.getUnitPrice() == null ? BigDecimal.ZERO : item.getUnitPrice();
        BigDecimal amount = qty.multiply(price).multiply(penaltyRate).setScale(4, RoundingMode.HALF_UP);

        Long payableId = findPayableId(tenantId, poId, po.getSupplierId());
        QualityClaim row = new QualityClaim();
        row.setTenantId(tenantId);
        row.setClaimNo(numberGenerator.generate("QCL"));
        row.setPoId(poId);
        row.setSupplierId(po.getSupplierId());
        row.setPayableId(payableId);
        row.setSku(sku);
        row.setItemName(item.getItemName());
        row.setQualityStatus(item.getQualityStatus());
        row.setClaimQty(qty);
        row.setUnitPrice(price);
        row.setPenaltyRate(penaltyRate);
        row.setClaimAmount(amount);
        row.setCurrencyCode(po.getCurrencyCode());
        row.setReason(truncate(reason));
        row.setStatus(DRAFT);
        try {
            mapper.insert(row);
        } catch (DuplicateKeyException dup) {
            QualityClaim raced = findByPoSku(tenantId, poId, sku);
            if (raced != null) return toView(raced);
            throw dup;
        }
        publish(row, ProcurementEvent.PU_QUALITY_CLAIM_CREATED, operatorId);
        return toView(row);
    }

    @Override
    @Transactional
    public QualityClaimDtos.View submit(Long tenantId, Long id, Long operatorId) {
        QualityClaim row = require(tenantId, id);
        requireState(row, DRAFT);
        assertTransition(DRAFT, SUBMITTED);
        row.setStatus(SUBMITTED);
        row.setSubmittedAt(LocalDateTime.now());
        mapper.updateById(row);
        publish(row, ProcurementEvent.PU_QUALITY_CLAIM_SUBMITTED, operatorId);
        return toView(row);
    }

    @Override
    @Transactional
    public QualityClaimDtos.View approve(Long tenantId, Long id, Long operatorId) {
        QualityClaim row = require(tenantId, id);
        requireState(row, SUBMITTED);
        assertTransition(SUBMITTED, APPROVED);
        row.setStatus(APPROVED);
        row.setApprovedAt(LocalDateTime.now());
        mapper.updateById(row);
        publish(row, ProcurementEvent.PU_QUALITY_CLAIM_APPROVED, operatorId);
        return toView(row);
    }

    @Override
    @Transactional
    public QualityClaimDtos.View reject(Long tenantId, Long id, String reason, Long operatorId) {
        QualityClaim row = require(tenantId, id);
        requireState(row, SUBMITTED, APPROVED);
        assertTransition(row.getStatus(), REJECTED);
        row.setStatus(REJECTED);
        row.setRejectReason(truncate(reason));
        mapper.updateById(row);
        publish(row, ProcurementEvent.PU_QUALITY_CLAIM_REJECTED, operatorId);
        return toView(row);
    }

    @Override
    @Transactional
    public QualityClaimDtos.View settle(Long tenantId, Long id, Long operatorId) {
        QualityClaim row = require(tenantId, id);
        requireState(row, APPROVED);
        assertTransition(APPROVED, SETTLED);
        if (row.getPayableId() == null) {
            throw new ProcurementException(ProcurementErrorCode.QUALITY_CLAIM_SETTLE_FAILED, "扣款单未关联应付单");
        }
        var payable = payableService.get(tenantId, row.getPayableId());
        if (payable == null || !"PAID".equals(payable.status())) {
            throw new FinanceException(FinanceErrorCode.PAYABLE_STATE_INVALID,
                    "关联应付单须为 PAID 才可红冲结算，当前=" + (payable == null ? "null" : payable.status()));
        }
        try {
            reversalService.redFlush(tenantId, row.getPayableId(), row.getClaimAmount(),
                    "质量扣款 " + row.getClaimNo(), operatorId);
        } catch (BizException e) {
            throw new ProcurementException(ProcurementErrorCode.QUALITY_CLAIM_SETTLE_FAILED, e.getMessage());
        }
        row.setStatus(SETTLED);
        row.setSettledAt(LocalDateTime.now());
        mapper.updateById(row);
        publish(row, ProcurementEvent.PU_QUALITY_CLAIM_SETTLED, operatorId);
        return toView(row);
    }

    // ==================== helpers ====================

    private QualityClaim require(Long tenantId, Long id) {
        QualityClaim row = mapper.selectById(id);
        if (row == null || !tenantId.equals(row.getTenantId())) {
            throw new ProcurementException(ProcurementErrorCode.QUALITY_CLAIM_NOT_FOUND);
        }
        return row;
    }

    private QualityClaim findByPoSku(Long tenantId, Long poId, String sku) {
        return mapper.selectOne(new QueryWrapper<QualityClaim>()
                .eq("tenant_id", tenantId).eq("po_id", poId).eq("sku", sku).last("LIMIT 1"));
    }

    private Long findPayableId(Long tenantId, Long poId, Long supplierId) {
        List<com.lumen.finance.dto.PayableDtos.View> rows =
                payableService.list(tenantId, null, supplierId).stream()
                        .filter(p -> poId.equals(p.poId())).toList();
        return rows.isEmpty() ? null : rows.get(0).id();
    }

    private void requireState(QualityClaim row, String... allowed) {
        boolean ok = false;
        for (String s : allowed) if (s.equals(row.getStatus())) ok = true;
        if (!ok) {
            throw new ProcurementException(ProcurementErrorCode.QUALITY_CLAIM_STATE_INVALID,
                    "当前状态=" + row.getStatus());
        }
    }

    private void assertTransition(String from, String to) {
        try {
            stateMachineEngine.assertTransition(SM, from, to);
        } catch (StateMachineException e) {
            throw new ProcurementException(ProcurementErrorCode.QUALITY_CLAIM_STATE_INVALID,
                    "状态机 [" + SM + "] 不允许 " + from + " → " + to + "：" + e.getMessage());
        }
    }

    private void publish(QualityClaim row, String eventType, Long operatorId) {
        eventBus.publish(ProcurementEvent.of(eventType, row.getTenantId(), row.getId(),
                row.getStatus(), row.getClaimAmount(), operatorId == null ? row.getReason() : "operator=" + operatorId));
    }

    private static String truncate(String s) {
        return s == null ? null : (s.length() > 255 ? s.substring(0, 255) : s);
    }

    private static QualityClaimDtos.View toView(QualityClaim r) {
        return new QualityClaimDtos.View(r.getId(), r.getClaimNo(), r.getPoId(), r.getSupplierId(),
                r.getPayableId(), r.getSku(), r.getItemName(), r.getQualityStatus(), r.getClaimQty(),
                r.getUnitPrice(), r.getPenaltyRate(), r.getClaimAmount(), r.getCurrencyCode(),
                r.getReason(), r.getStatus(), r.getRejectReason(), r.getSubmittedAt(), r.getApprovedAt(),
                r.getSettledAt(), r.getCreatedAt());
    }
}
