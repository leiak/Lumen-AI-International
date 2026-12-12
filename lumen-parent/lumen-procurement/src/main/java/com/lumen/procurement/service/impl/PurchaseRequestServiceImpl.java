package com.lumen.procurement.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.procurement.ProcurementErrorCode;
import com.lumen.procurement.ProcurementException;
import com.lumen.procurement.dto.ProcurementDtos;
import com.lumen.procurement.entity.PurchaseRequest;
import com.lumen.procurement.entity.PurchaseRequestItem;
import com.lumen.procurement.event.ProcurementEvent;
import com.lumen.procurement.mapper.PurchaseRequestItemMapper;
import com.lumen.procurement.mapper.PurchaseRequestMapper;
import com.lumen.procurement.service.PurchaseApprovalPolicy;
import com.lumen.procurement.service.PurchaseRequestService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** 采购申请服务实现. */
@Service
@RequiredArgsConstructor
public class PurchaseRequestServiceImpl implements PurchaseRequestService {

    private static final String SM = "PURCHASE_REQUEST";
    private static final String DRAFT = "DRAFT";
    private static final Set<String> TYPES = Set.of(
            "FUEL", "PARTS", "PACKAGING", "MATERIAL", "AGENT", "SERVICE");

    private final PurchaseRequestMapper mapper;
    private final PurchaseRequestItemMapper itemMapper;
    private final NumberGenerator numberGenerator;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;
    private final PurchaseApprovalPolicy approvalPolicy;

    @Override
    @Transactional
    public ProcurementDtos.RequestView create(Long tenantId, ProcurementDtos.CreateRequestRequest req) {
        if (req == null || req.requestId() == null || req.requestId().isBlank()
                || req.requestedBy() == null || req.reqType() == null) {
            throw new ProcurementException(ProcurementErrorCode.PARAM_INVALID);
        }
        if (!TYPES.contains(req.reqType())) {
            throw new ProcurementException(ProcurementErrorCode.PARAM_INVALID, "reqType=" + req.reqType());
        }

        PurchaseRequest existing = mapper.selectOne(new LambdaQueryWrapper<PurchaseRequest>()
                .eq(PurchaseRequest::getTenantId, tenantId)
                .eq(PurchaseRequest::getRequestId, req.requestId())
                .last("LIMIT 1"));
        if (existing != null) {
            return toView(existing, itemsOf(tenantId, existing.getId()));
        }

        if (req.items() == null || req.items().isEmpty()) {
            throw new ProcurementException(ProcurementErrorCode.REQUEST_ITEM_INVALID, "明细不能为空");
        }

        Set<String> skus = new HashSet<>();
        BigDecimal total = BigDecimal.ZERO;
        for (ProcurementDtos.RequestItemRequest item : req.items()) {
            validateItem(item, skus);
            total = total.add(amountOf(item));
        }

        PurchaseRequest row = new PurchaseRequest();
        row.setTenantId(tenantId);
        row.setPrNo(numberGenerator.generate("PR"));
        row.setRequestId(req.requestId());
        row.setRequestedBy(req.requestedBy());
        row.setReqType(req.reqType());
        row.setBudgetAmount(req.budgetAmount() == null ? total : req.budgetAmount());
        row.setTotalAmount(total);
        row.setCurrencyCode(req.currencyCode() == null || req.currencyCode().isBlank()
                ? "CNY" : req.currencyCode());
        row.setRequestStatus(DRAFT);
        row.setRemark(req.remark());
        mapper.insert(row);

        for (ProcurementDtos.RequestItemRequest item : req.items()) {
            PurchaseRequestItem line = new PurchaseRequestItem();
            line.setTenantId(tenantId);
            line.setPrId(row.getId());
            line.setSku(item.sku());
            line.setItemName(item.itemName());
            line.setQty(item.qty());
            line.setUnitPrice(item.unitPrice());
            line.setAmount(amountOf(item));
            line.setUom(item.uom());
            itemMapper.insert(line);
        }
        return toView(row, itemsOf(tenantId, row.getId()));
    }

    @Override
    @Transactional
    public ProcurementDtos.RequestView submit(Long tenantId, Long requestId) {
        PurchaseRequest row = require(tenantId, requestId);
        List<PurchaseRequestItem> items = itemsOf(tenantId, requestId);
        if (items.isEmpty() || row.getTotalAmount() == null
                || row.getTotalAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new ProcurementException(ProcurementErrorCode.REQUEST_ITEM_INVALID);
        }
        if (row.getBudgetAmount() != null && row.getTotalAmount().compareTo(row.getBudgetAmount()) > 0) {
            throw new ProcurementException(ProcurementErrorCode.BUDGET_EXCEEDED,
                    "total=" + row.getTotalAmount() + ", budget=" + row.getBudgetAmount());
        }
        return transition(tenantId, requestId, "submit", "PENDING_APPROVAL",
                ProcurementEvent.PU_REQUESTED, r -> {}, null);
    }

    @Override
    @Transactional
    public ProcurementDtos.RequestView approve(Long tenantId, Long requestId,
                                               ProcurementDtos.DecisionRequest decision) {
        if (decision == null || decision.approverId() == null) {
            throw new ProcurementException(ProcurementErrorCode.APPROVAL_REQUIRED);
        }
        PurchaseRequest row = require(tenantId, requestId);
        if (!approvalPolicy.approve(row.getReqType(), row.getTotalAmount(),
                row.getBudgetAmount(), decision.approvalLevel())) {
            throw new ProcurementException(ProcurementErrorCode.APPROVAL_REJECTED,
                    "金额=" + row.getTotalAmount() + ", 级别=" + decision.approvalLevel());
        }
        return transition(tenantId, requestId, "approve", "APPROVED",
                ProcurementEvent.PU_APPROVED, r -> {
                    r.setApproverId(decision.approverId());
                    r.setDecisionAt(LocalDateTime.now());
                    r.setDecisionReason(decision.reason());
                }, decision.reason());
    }

    @Override
    @Transactional
    public ProcurementDtos.RequestView reject(Long tenantId, Long requestId,
                                              ProcurementDtos.DecisionRequest decision) {
        if (decision == null || decision.approverId() == null
                || decision.reason() == null || decision.reason().isBlank()) {
            throw new ProcurementException(ProcurementErrorCode.APPROVAL_REQUIRED, "驳回原因必填");
        }
        return transition(tenantId, requestId, "reject", "REJECTED",
                ProcurementEvent.PU_REJECTED, r -> {
                    r.setApproverId(decision.approverId());
                    r.setDecisionAt(LocalDateTime.now());
                    r.setDecisionReason(decision.reason());
                }, decision.reason());
    }

    @Override
    public ProcurementDtos.RequestView get(Long tenantId, Long requestId) {
        PurchaseRequest row = require(tenantId, requestId);
        return toView(row, itemsOf(tenantId, requestId));
    }

    @Override
    public List<ProcurementDtos.RequestView> list(Long tenantId, String status) {
        return mapper.selectList(new LambdaQueryWrapper<PurchaseRequest>()
                        .eq(PurchaseRequest::getTenantId, tenantId)
                        .eq(status != null && !status.isBlank(), PurchaseRequest::getRequestStatus, status)
                        .orderByDesc(PurchaseRequest::getId))
                .stream().map(r -> toView(r, itemsOf(tenantId, r.getId()))).toList();
    }

    private ProcurementDtos.RequestView transition(Long tenantId, Long requestId, String action,
                                                   String to, String eventType,
                                                   Consumer<PurchaseRequest> mutator, String reason) {
        PurchaseRequest row = require(tenantId, requestId);
        String from = row.getRequestStatus();
        stateMachineEngine.assertTransition(SM, from, to);
        mutator.accept(row);
        row.setRequestStatus(to);
        int updated = mapper.update(row, new LambdaUpdateWrapper<PurchaseRequest>()
                .eq(PurchaseRequest::getId, requestId)
                .eq(PurchaseRequest::getTenantId, tenantId)
                .eq(PurchaseRequest::getRequestStatus, from));
        if (updated == 0) {
            throw new ProcurementException(ProcurementErrorCode.REQUEST_STATE_INVALID, "并发冲突");
        }
        eventBus.publish(ProcurementEvent.of(eventType, tenantId, row.getId(),
                to, row.getTotalAmount(), reason));
        return toView(row, itemsOf(tenantId, requestId));
    }

    private PurchaseRequest require(Long tenantId, Long requestId) {
        PurchaseRequest row = mapper.selectOne(new LambdaQueryWrapper<PurchaseRequest>()
                .eq(PurchaseRequest::getTenantId, tenantId)
                .eq(PurchaseRequest::getId, requestId)
                .last("LIMIT 1"));
        if (row == null) throw new ProcurementException(ProcurementErrorCode.REQUEST_NOT_FOUND);
        return row;
    }

    private List<PurchaseRequestItem> itemsOf(Long tenantId, Long requestId) {
        return itemMapper.selectList(new LambdaQueryWrapper<PurchaseRequestItem>()
                .eq(PurchaseRequestItem::getTenantId, tenantId)
                .eq(PurchaseRequestItem::getPrId, requestId)
                .orderByAsc(PurchaseRequestItem::getId));
    }

    private void validateItem(ProcurementDtos.RequestItemRequest item, Set<String> skus) {
        if (item == null || item.sku() == null || item.sku().isBlank()
                || item.qty() == null || item.qty().compareTo(BigDecimal.ZERO) <= 0
                || item.unitPrice() == null || item.unitPrice().compareTo(BigDecimal.ZERO) < 0) {
            throw new ProcurementException(ProcurementErrorCode.REQUEST_ITEM_INVALID);
        }
        if (!skus.add(item.sku())) {
            throw new ProcurementException(ProcurementErrorCode.REQUEST_ITEM_INVALID, "重复 SKU: " + item.sku());
        }
    }

    private BigDecimal amountOf(ProcurementDtos.RequestItemRequest item) {
        return item.qty().multiply(item.unitPrice()).setScale(4, RoundingMode.HALF_UP);
    }

    private ProcurementDtos.RequestView toView(PurchaseRequest r, List<PurchaseRequestItem> items) {
        List<ProcurementDtos.RequestItemView> views = items.stream()
                .map(i -> new ProcurementDtos.RequestItemView(i.getId(), i.getSku(), i.getItemName(),
                        i.getQty(), i.getUnitPrice(), i.getAmount(), i.getUom()))
                .toList();
        return new ProcurementDtos.RequestView(r.getId(), r.getPrNo(), r.getRequestId(),
                r.getRequestedBy(), r.getReqType(), r.getBudgetAmount(), r.getTotalAmount(),
                r.getCurrencyCode(), r.getRequestStatus(), r.getApproverId(), r.getDecisionAt(),
                r.getDecisionReason(), r.getPoId(), r.getRemark(), views);
    }
}
