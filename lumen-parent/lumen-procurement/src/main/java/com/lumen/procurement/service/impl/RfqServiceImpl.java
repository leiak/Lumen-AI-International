package com.lumen.procurement.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.extension.state.StateMachineException;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.procurement.ProcurementErrorCode;
import com.lumen.procurement.ProcurementException;
import com.lumen.procurement.dto.RfqDtos;
import com.lumen.procurement.entity.PurchaseOrder;
import com.lumen.procurement.entity.PurchaseOrderItem;
import com.lumen.procurement.entity.PurchaseRequest;
import com.lumen.procurement.entity.PurchaseSupplier;
import com.lumen.procurement.entity.Rfq;
import com.lumen.procurement.entity.RfqItem;
import com.lumen.procurement.entity.RfqQuote;
import com.lumen.procurement.entity.RfqQuoteItem;
import com.lumen.procurement.entity.RfqSupplier;
import com.lumen.procurement.event.ProcurementEvent;
import com.lumen.procurement.mapper.PurchaseOrderItemMapper;
import com.lumen.procurement.mapper.PurchaseOrderMapper;
import com.lumen.procurement.mapper.PurchaseRequestMapper;
import com.lumen.procurement.mapper.PurchaseSupplierMapper;
import com.lumen.procurement.mapper.RfqItemMapper;
import com.lumen.procurement.mapper.RfqMapper;
import com.lumen.procurement.mapper.RfqQuoteItemMapper;
import com.lumen.procurement.mapper.RfqQuoteMapper;
import com.lumen.procurement.mapper.RfqSupplierMapper;
import com.lumen.procurement.service.RfqService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 4.52 采购询比价与多轮报价实现（多轮报价 → 对比 → 授标 → 转采购订单）. */
@Slf4j
@Service
@RequiredArgsConstructor
public class RfqServiceImpl implements RfqService {

    private static final String RFQ_SM = "RFQ";
    private static final String QUOTE_SM = "RFQ_QUOTE";
    private static final String DRAFT = "DRAFT";
    private static final String OPEN = "OPEN";
    private static final String CLOSED = "CLOSED";
    private static final String AWARDED = "AWARDED";
    private static final String CANCELLED = "CANCELLED";
    private static final String SUBMITTED = "SUBMITTED";
    private static final String WITHDRAWN = "WITHDRAWN";
    private static final String NOT_AWARDED = "NOT_AWARDED";

    private final RfqMapper rfqMapper;
    private final RfqItemMapper rfqItemMapper;
    private final RfqSupplierMapper rfqSupplierMapper;
    private final RfqQuoteMapper quoteMapper;
    private final RfqQuoteItemMapper quoteItemMapper;
    private final PurchaseSupplierMapper supplierMapper;
    private final PurchaseRequestMapper requestMapper;
    private final PurchaseOrderMapper orderMapper;
    private final PurchaseOrderItemMapper orderItemMapper;
    private final NumberGenerator numberGenerator;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;

    @Override
    @Transactional
    public RfqDtos.View create(Long tenantId, RfqDtos.CreateRequest req, Long operatorId) {
        if (req == null || req.title() == null || req.title().isBlank()) {
            throw new ProcurementException(ProcurementErrorCode.PARAM_INVALID, "询价标题不能为空");
        }
        if (req.items() == null || req.items().isEmpty()) {
            throw new ProcurementException(ProcurementErrorCode.RFQ_ITEMS_INVALID, "询价明细不能为空");
        }
        Set<String> skus = new HashSet<>();
        for (RfqDtos.ItemRequest item : req.items()) {
            if (item == null || item.sku() == null || item.sku().isBlank()
                    || item.qty() == null || item.qty().signum() <= 0 || !skus.add(item.sku().trim())) {
                throw new ProcurementException(ProcurementErrorCode.RFQ_ITEMS_INVALID);
            }
        }
        if (req.supplierIds() == null || req.supplierIds().isEmpty()) {
            throw new ProcurementException(ProcurementErrorCode.RFQ_SUPPLIERS_INVALID, "受邀供应商不能为空");
        }
        Set<Long> supplierIds = new HashSet<>();
        for (Long supplierId : req.supplierIds()) {
            if (supplierId == null || !supplierIds.add(supplierId)) {
                throw new ProcurementException(ProcurementErrorCode.RFQ_SUPPLIERS_INVALID);
            }
            PurchaseSupplier supplier = supplierMapper.selectById(supplierId);
            if (supplier == null || !tenantId.equals(supplier.getTenantId())) {
                throw new ProcurementException(ProcurementErrorCode.RFQ_SUPPLIERS_INVALID,
                        "供应商不存在: " + supplierId);
            }
            if (!"ACTIVE".equals(supplier.getSupplierStatus())) {
                throw new ProcurementException(ProcurementErrorCode.SUPPLIER_INACTIVE,
                        "供应商已停用: " + supplierId);
            }
        }
        if (req.prId() != null) {
            PurchaseRequest pr = requestMapper.selectById(req.prId());
            if (pr == null || !tenantId.equals(pr.getTenantId())
                    || !"APPROVED".equals(pr.getRequestStatus())) {
                throw new ProcurementException(ProcurementErrorCode.RFQ_PR_INVALID);
            }
        }

        Rfq rfq = new Rfq();
        rfq.setTenantId(tenantId);
        rfq.setRfqNo(numberGenerator.generate("RFQ"));
        rfq.setTitle(truncate(req.title().trim(), 255));
        rfq.setPrId(req.prId());
        rfq.setCurrencyCode(req.currencyCode() == null || req.currencyCode().isBlank()
                ? "CNY" : truncate(req.currencyCode().trim(), 8));
        rfq.setCurrentRound(1);
        rfq.setDeadline(req.deadline());
        rfq.setRfqStatus(DRAFT);
        rfq.setRemark(truncate(req.remark(), 500));
        rfqMapper.insert(rfq);

        for (RfqDtos.ItemRequest src : req.items()) {
            RfqItem item = new RfqItem();
            item.setTenantId(tenantId);
            item.setRfqId(rfq.getId());
            item.setSku(src.sku().trim());
            item.setItemName(truncate(src.itemName(), 128));
            item.setQty(src.qty());
            item.setUom(truncate(src.uom(), 16));
            rfqItemMapper.insert(item);
        }
        for (Long supplierId : req.supplierIds()) {
            RfqSupplier row = new RfqSupplier();
            row.setTenantId(tenantId);
            row.setRfqId(rfq.getId());
            row.setSupplierId(supplierId);
            rfqSupplierMapper.insert(row);
        }
        publishRfq(rfq, ProcurementEvent.PU_RFQ_CREATED, BigDecimal.ZERO,
                "items=" + req.items().size() + ";suppliers=" + req.supplierIds().size(), operatorId);
        return toView(rfq);
    }

    @Override
    public List<RfqDtos.View> list(Long tenantId, String status) {
        return rfqMapper.selectList(new LambdaQueryWrapper<Rfq>()
                        .eq(Rfq::getTenantId, tenantId)
                        .eq(status != null && !status.isBlank(), Rfq::getRfqStatus, status)
                        .orderByDesc(Rfq::getId))
                .stream().map(this::toView).toList();
    }

    @Override
    public RfqDtos.View get(Long tenantId, Long rfqId) {
        return toView(requireRfq(tenantId, rfqId));
    }

    @Override
    public List<RfqDtos.QuoteView> quotes(Long tenantId, Long rfqId, Integer roundNo, Long supplierId) {
        requireRfq(tenantId, rfqId);
        return quoteMapper.selectList(new LambdaQueryWrapper<RfqQuote>()
                        .eq(RfqQuote::getTenantId, tenantId)
                        .eq(RfqQuote::getRfqId, rfqId)
                        .eq(roundNo != null, RfqQuote::getRoundNo, roundNo)
                        .eq(supplierId != null, RfqQuote::getSupplierId, supplierId)
                        .orderByAsc(RfqQuote::getRoundNo)
                        .orderByAsc(RfqQuote::getId))
                .stream().map(this::toQuoteView).toList();
    }

    @Override
    public RfqDtos.CompareView compare(Long tenantId, Long rfqId, Integer roundNo) {
        Rfq rfq = requireRfq(tenantId, rfqId);
        int round = roundNo != null ? roundNo : rfq.getCurrentRound();
        List<RfqQuote> quotes = quoteMapper.selectList(quoteRoundQuery(tenantId, rfqId, round));
        List<RfqQuote> rankable = quotes.stream()
                .filter(q -> SUBMITTED.equals(q.getQuoteStatus()) || AWARDED.equals(q.getQuoteStatus()))
                .sorted(Comparator.comparing(RfqQuote::getTotalAmount,
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(RfqQuote::getId))
                .toList();
        List<RfqQuote> others = quotes.stream()
                .filter(q -> !SUBMITTED.equals(q.getQuoteStatus()) && !AWARDED.equals(q.getQuoteStatus()))
                .sorted(Comparator.comparing(RfqQuote::getId))
                .toList();
        List<RfqDtos.CompareRow> rows = new ArrayList<>();
        int rank = 1;
        for (RfqQuote q : rankable) rows.add(compareRow(rank++, q));
        for (RfqQuote q : others) rows.add(compareRow(null, q));
        return new RfqDtos.CompareView(rfqId, round, rows);
    }

    @Override
    @Transactional
    public RfqDtos.View open(Long tenantId, Long rfqId, Long operatorId) {
        Rfq rfq = requireRfq(tenantId, rfqId);
        requireRfqStatus(rfq, DRAFT);
        if (rfq.getDeadline() != null && rfq.getDeadline().isBefore(LocalDateTime.now())) {
            throw new ProcurementException(ProcurementErrorCode.RFQ_STATE_INVALID, "报价截止时间已过");
        }
        assertTransition(rfq, DRAFT, OPEN);
        rfq.setRfqStatus(OPEN);
        rfqMapper.updateById(rfq);
        publishRfq(rfq, ProcurementEvent.PU_RFQ_OPENED, BigDecimal.ZERO,
                "round=" + rfq.getCurrentRound(), operatorId);
        return toView(rfq);
    }

    @Override
    @Transactional
    public RfqDtos.QuoteView submitQuote(Long tenantId, Long rfqId, RfqDtos.SubmitQuoteRequest req,
                                         Long operatorId) {
        Rfq rfq = requireRfq(tenantId, rfqId);
        requireRfqStatus(rfq, OPEN);
        if (rfq.getDeadline() != null && rfq.getDeadline().isBefore(LocalDateTime.now())) {
            throw new ProcurementException(ProcurementErrorCode.RFQ_STATE_INVALID, "已过报价截止时间");
        }
        if (req == null || req.supplierId() == null) {
            throw new ProcurementException(ProcurementErrorCode.PARAM_INVALID);
        }
        if (req.leadDays() != null && req.leadDays() < 0) {
            throw new ProcurementException(ProcurementErrorCode.PARAM_INVALID, "交期天数不能为负");
        }
        long invited = rfqSupplierMapper.selectCount(new LambdaQueryWrapper<RfqSupplier>()
                .eq(RfqSupplier::getTenantId, tenantId)
                .eq(RfqSupplier::getRfqId, rfqId)
                .eq(RfqSupplier::getSupplierId, req.supplierId()));
        if (invited <= 0) {
            throw new ProcurementException(ProcurementErrorCode.RFQ_SUPPLIER_NOT_INVITED);
        }
        List<RfqItem> rfqItems = itemsOf(tenantId, rfqId);
        if (rfqItems.isEmpty()) {
            throw new ProcurementException(ProcurementErrorCode.RFQ_ITEMS_INVALID);
        }
        Map<String, RfqItem> bySku = new LinkedHashMap<>();
        for (RfqItem i : rfqItems) bySku.put(i.getSku(), i);
        if (req.items() == null || req.items().size() != bySku.size()) {
            throw new ProcurementException(ProcurementErrorCode.RFQ_QUOTE_ITEMS_INVALID,
                    "报价明细须覆盖全部询价 SKU");
        }
        Set<String> seen = new HashSet<>();
        BigDecimal total = BigDecimal.ZERO;
        List<RfqQuoteItem> lines = new ArrayList<>();
        for (RfqDtos.QuoteItemRequest src : req.items()) {
            if (src == null || src.sku() == null || src.sku().isBlank() || src.unitPrice() == null
                    || src.unitPrice().signum() < 0) {
                throw new ProcurementException(ProcurementErrorCode.RFQ_QUOTE_ITEMS_INVALID);
            }
            String sku = src.sku().trim();
            RfqItem item = bySku.get(sku);
            if (item == null || !seen.add(sku)) {
                throw new ProcurementException(ProcurementErrorCode.RFQ_QUOTE_ITEMS_INVALID,
                        "未知或重复 SKU: " + sku);
            }
            BigDecimal amount = item.getQty().multiply(src.unitPrice()).setScale(4, RoundingMode.HALF_UP);
            RfqQuoteItem line = new RfqQuoteItem();
            line.setTenantId(tenantId);
            line.setSku(sku);
            line.setItemName(item.getItemName());
            line.setQty(item.getQty());
            line.setUnitPrice(src.unitPrice());
            line.setAmount(amount);
            line.setUom(item.getUom());
            lines.add(line);
            total = total.add(amount);
        }

        RfqQuote existing = quoteMapper.selectOne(new LambdaQueryWrapper<RfqQuote>()
                .eq(RfqQuote::getTenantId, tenantId)
                .eq(RfqQuote::getRfqId, rfqId)
                .eq(RfqQuote::getRoundNo, rfq.getCurrentRound())
                .eq(RfqQuote::getSupplierId, req.supplierId())
                .last("LIMIT 1"));
        boolean revised = existing != null;
        RfqQuote quote;
        if (revised) {
            quote = existing;
            if (!SUBMITTED.equals(quote.getQuoteStatus())) {
                throw new ProcurementException(ProcurementErrorCode.RFQ_QUOTE_STATE_INVALID,
                        "当前报价状态=" + quote.getQuoteStatus());
            }
            quote.setTotalAmount(total);
            quote.setLeadDays(req.leadDays());
            quote.setValidUntil(req.validUntil());
            quote.setRemark(truncate(req.remark(), 500));
            quote.setRevision(quote.getRevision() == null ? 2 : quote.getRevision() + 1);
            quote.setSubmittedAt(LocalDateTime.now());
            quoteMapper.updateById(quote);
            // 同轮修订：SKU 集合与询价明细一致，按 SKU 原地更新（逻辑删除会撞 uk_rfq_quote_item）
            Map<String, RfqQuoteItem> existingLines = new LinkedHashMap<>();
            for (RfqQuoteItem old : quoteItemsOf(tenantId, quote.getId())) {
                existingLines.put(old.getSku(), old);
            }
            for (RfqQuoteItem line : lines) {
                RfqQuoteItem old = existingLines.get(line.getSku());
                if (old != null) {
                    old.setQty(line.getQty());
                    old.setUnitPrice(line.getUnitPrice());
                    old.setAmount(line.getAmount());
                    old.setItemName(line.getItemName());
                    old.setUom(line.getUom());
                    quoteItemMapper.updateById(old);
                } else {
                    line.setQuoteId(quote.getId());
                    quoteItemMapper.insert(line);
                }
            }
        } else {
            quote = new RfqQuote();
            quote.setTenantId(tenantId);
            quote.setRfqId(rfqId);
            quote.setRoundNo(rfq.getCurrentRound());
            quote.setSupplierId(req.supplierId());
            quote.setTotalAmount(total);
            quote.setCurrencyCode(rfq.getCurrencyCode());
            quote.setLeadDays(req.leadDays());
            quote.setValidUntil(req.validUntil());
            quote.setQuoteStatus(SUBMITTED);
            quote.setRevision(1);
            quote.setRemark(truncate(req.remark(), 500));
            quote.setSubmittedAt(LocalDateTime.now());
            quoteMapper.insert(quote);
            for (RfqQuoteItem line : lines) {
                line.setQuoteId(quote.getId());
                quoteItemMapper.insert(line);
            }
        }
        publishQuote(quote, ProcurementEvent.PU_RFQ_QUOTE_SUBMITTED,
                "round=" + quote.getRoundNo() + ";revision=" + quote.getRevision(), operatorId);
        return toQuoteView(quote);
    }

    @Override
    @Transactional
    public RfqDtos.QuoteView withdrawQuote(Long tenantId, Long rfqId, Long quoteId, Long operatorId) {
        Rfq rfq = requireRfq(tenantId, rfqId);
        requireRfqStatus(rfq, OPEN);
        RfqQuote quote = quoteMapper.selectById(quoteId);
        if (quote == null || !tenantId.equals(quote.getTenantId()) || !rfqId.equals(quote.getRfqId())) {
            throw new ProcurementException(ProcurementErrorCode.RFQ_QUOTE_NOT_FOUND);
        }
        if (!SUBMITTED.equals(quote.getQuoteStatus())) {
            throw new ProcurementException(ProcurementErrorCode.RFQ_QUOTE_STATE_INVALID,
                    "当前报价状态=" + quote.getQuoteStatus());
        }
        assertQuoteTransition(SUBMITTED, WITHDRAWN);
        quote.setQuoteStatus(WITHDRAWN);
        quoteMapper.updateById(quote);
        publishQuote(quote, ProcurementEvent.PU_RFQ_QUOTE_WITHDRAWN,
                "round=" + quote.getRoundNo(), operatorId);
        return toQuoteView(quote);
    }

    @Override
    @Transactional
    public RfqDtos.View closeRound(Long tenantId, Long rfqId, Long operatorId) {
        Rfq rfq = requireRfq(tenantId, rfqId);
        requireRfqStatus(rfq, OPEN);
        long submitted = quoteMapper.selectCount(new LambdaQueryWrapper<RfqQuote>()
                .eq(RfqQuote::getTenantId, tenantId)
                .eq(RfqQuote::getRfqId, rfqId)
                .eq(RfqQuote::getRoundNo, rfq.getCurrentRound())
                .eq(RfqQuote::getQuoteStatus, SUBMITTED));
        if (submitted <= 0) {
            throw new ProcurementException(ProcurementErrorCode.RFQ_NO_QUOTES);
        }
        assertTransition(rfq, OPEN, CLOSED);
        rfq.setRfqStatus(CLOSED);
        rfqMapper.updateById(rfq);
        publishRfq(rfq, ProcurementEvent.PU_RFQ_ROUND_CLOSED, BigDecimal.ZERO,
                "round=" + rfq.getCurrentRound(), operatorId);
        return toView(rfq);
    }

    @Override
    @Transactional
    public RfqDtos.View nextRound(Long tenantId, Long rfqId, Long operatorId) {
        Rfq rfq = requireRfq(tenantId, rfqId);
        requireRfqStatus(rfq, CLOSED);
        assertTransition(rfq, CLOSED, OPEN);
        int next = (rfq.getCurrentRound() == null ? 1 : rfq.getCurrentRound()) + 1;
        rfq.setCurrentRound(next);
        rfq.setRfqStatus(OPEN);
        rfqMapper.updateById(rfq);
        publishRfq(rfq, ProcurementEvent.PU_RFQ_OPENED, BigDecimal.ZERO,
                "round=" + next, operatorId);
        return toView(rfq);
    }

    @Override
    @Transactional
    public RfqDtos.View award(Long tenantId, Long rfqId, RfqDtos.AwardRequest req, Long operatorId) {
        Rfq rfq = requireRfq(tenantId, rfqId);
        requireRfqStatus(rfq, CLOSED);
        if (req == null || req.quoteId() == null) {
            throw new ProcurementException(ProcurementErrorCode.PARAM_INVALID);
        }
        RfqQuote winner = quoteMapper.selectById(req.quoteId());
        if (winner == null || !tenantId.equals(winner.getTenantId()) || !rfqId.equals(winner.getRfqId())) {
            throw new ProcurementException(ProcurementErrorCode.RFQ_QUOTE_NOT_FOUND);
        }
        if (!SUBMITTED.equals(winner.getQuoteStatus())
                || !Objects.equals(winner.getRoundNo(), rfq.getCurrentRound())) {
            throw new ProcurementException(ProcurementErrorCode.RFQ_QUOTE_NOT_AWARDABLE);
        }
        List<RfqQuote> sameRound = quoteMapper.selectList(new LambdaQueryWrapper<RfqQuote>()
                .eq(RfqQuote::getTenantId, tenantId)
                .eq(RfqQuote::getRfqId, rfqId)
                .eq(RfqQuote::getRoundNo, rfq.getCurrentRound())
                .eq(RfqQuote::getQuoteStatus, SUBMITTED));
        assertTransition(rfq, CLOSED, AWARDED);
        assertQuoteTransition(SUBMITTED, AWARDED);
        for (RfqQuote other : sameRound) {
            if (other.getId().equals(winner.getId())) continue;
            assertQuoteTransition(SUBMITTED, NOT_AWARDED);
            other.setQuoteStatus(NOT_AWARDED);
            quoteMapper.updateById(other);
        }
        winner.setQuoteStatus(AWARDED);
        quoteMapper.updateById(winner);
        rfq.setRfqStatus(AWARDED);
        rfq.setAwardedQuoteId(winner.getId());
        rfq.setAwardedSupplierId(winner.getSupplierId());
        rfq.setAwardedAmount(winner.getTotalAmount());
        rfqMapper.updateById(rfq);
        publishRfq(rfq, ProcurementEvent.PU_RFQ_AWARDED, winner.getTotalAmount(),
                "supplier=" + winner.getSupplierId() + ";quote=" + winner.getId(), operatorId);
        return toView(rfq);
    }

    @Override
    @Transactional
    public RfqDtos.View cancel(Long tenantId, Long rfqId, String reason, Long operatorId) {
        Rfq rfq = requireRfq(tenantId, rfqId);
        if (!Set.of(DRAFT, OPEN, CLOSED).contains(rfq.getRfqStatus())) {
            throw new ProcurementException(ProcurementErrorCode.RFQ_STATE_INVALID,
                    "当前状态=" + rfq.getRfqStatus());
        }
        assertTransition(rfq, rfq.getRfqStatus(), CANCELLED);
        rfq.setRfqStatus(CANCELLED);
        rfq.setCancelReason(truncate(reason, 255));
        rfqMapper.updateById(rfq);
        publishRfq(rfq, ProcurementEvent.PU_RFQ_CANCELLED,
                rfq.getAwardedAmount() == null ? BigDecimal.ZERO : rfq.getAwardedAmount(),
                reason == null ? "" : reason, operatorId);
        return toView(rfq);
    }

    @Override
    @Transactional
    public RfqDtos.View convertToPo(Long tenantId, Long rfqId, Long operatorId) {
        Rfq rfq = requireRfq(tenantId, rfqId);
        if (!AWARDED.equals(rfq.getRfqStatus())) {
            throw new ProcurementException(ProcurementErrorCode.RFQ_NOT_AWARDED);
        }
        if (rfq.getPoId() != null) {
            log.info("rfq convertToPo: 已转单，幂等返回 tenant={} rfqId={} poId={}",
                    tenantId, rfqId, rfq.getPoId());
            return toView(rfq);
        }
        RfqQuote winner = quoteMapper.selectById(rfq.getAwardedQuoteId());
        if (winner == null || !tenantId.equals(winner.getTenantId()) || !rfqId.equals(winner.getRfqId())) {
            throw new ProcurementException(ProcurementErrorCode.RFQ_QUOTE_NOT_FOUND);
        }
        PurchaseSupplier supplier = supplierMapper.selectById(winner.getSupplierId());
        if (supplier == null || !tenantId.equals(supplier.getTenantId())) {
            throw new ProcurementException(ProcurementErrorCode.SUPPLIER_NOT_FOUND);
        }
        if (!"ACTIVE".equals(supplier.getSupplierStatus())) {
            throw new ProcurementException(ProcurementErrorCode.SUPPLIER_INACTIVE);
        }
        List<RfqQuoteItem> quoteItems = quoteItemsOf(tenantId, winner.getId());

        PurchaseOrder po = new PurchaseOrder();
        po.setTenantId(tenantId);
        po.setPoNo(numberGenerator.generate("PO"));
        po.setPrId(null);
        po.setSupplierId(winner.getSupplierId());
        po.setContractId(null);
        po.setPoStatus(DRAFT);
        po.setOrderAmount(winner.getTotalAmount());
        po.setCurrencyCode(rfq.getCurrencyCode());
        po.setRemark(truncate("询比价 " + rfq.getRfqNo() + " 授标生成", 500));
        orderMapper.insert(po);

        for (RfqQuoteItem src : quoteItems) {
            PurchaseOrderItem line = new PurchaseOrderItem();
            line.setTenantId(tenantId);
            line.setPoId(po.getId());
            line.setSku(src.getSku());
            line.setItemName(src.getItemName());
            line.setQty(src.getQty());
            line.setUnitPrice(src.getUnitPrice());
            line.setAmount(src.getAmount());
            line.setReceivedQty(BigDecimal.ZERO);
            line.setQualityStatus("PENDING");
            line.setUom(src.getUom());
            orderItemMapper.insert(line);
        }
        rfq.setPoId(po.getId());
        rfqMapper.updateById(rfq);
        publishRfq(rfq, ProcurementEvent.PU_RFQ_CONVERTED, winner.getTotalAmount(),
                "poId=" + po.getId() + ";supplier=" + winner.getSupplierId(), operatorId);
        return toView(rfq);
    }

    // ==================== helpers ====================

    private Rfq requireRfq(Long tenantId, Long rfqId) {
        Rfq rfq = rfqMapper.selectById(rfqId);
        if (rfq == null || !tenantId.equals(rfq.getTenantId())) {
            throw new ProcurementException(ProcurementErrorCode.RFQ_NOT_FOUND);
        }
        return rfq;
    }

    private void requireRfqStatus(Rfq rfq, String expected) {
        if (!expected.equals(rfq.getRfqStatus())) {
            throw new ProcurementException(ProcurementErrorCode.RFQ_STATE_INVALID,
                    "当前状态=" + rfq.getRfqStatus() + "，要求=" + expected);
        }
    }

    private List<RfqItem> itemsOf(Long tenantId, Long rfqId) {
        return rfqItemMapper.selectList(new LambdaQueryWrapper<RfqItem>()
                .eq(RfqItem::getTenantId, tenantId)
                .eq(RfqItem::getRfqId, rfqId)
                .orderByAsc(RfqItem::getId));
    }

    private List<Long> supplierIdsOf(Long tenantId, Long rfqId) {
        return rfqSupplierMapper.selectList(new LambdaQueryWrapper<RfqSupplier>()
                        .eq(RfqSupplier::getTenantId, tenantId)
                        .eq(RfqSupplier::getRfqId, rfqId)
                        .orderByAsc(RfqSupplier::getId))
                .stream().map(RfqSupplier::getSupplierId).toList();
    }

    private List<RfqQuoteItem> quoteItemsOf(Long tenantId, Long quoteId) {
        return quoteItemMapper.selectList(new LambdaQueryWrapper<RfqQuoteItem>()
                .eq(RfqQuoteItem::getTenantId, tenantId)
                .eq(RfqQuoteItem::getQuoteId, quoteId)
                .orderByAsc(RfqQuoteItem::getId));
    }

    private static LambdaQueryWrapper<RfqQuote> quoteRoundQuery(Long tenantId, Long rfqId, int round) {
        return new LambdaQueryWrapper<RfqQuote>()
                .eq(RfqQuote::getTenantId, tenantId)
                .eq(RfqQuote::getRfqId, rfqId)
                .eq(RfqQuote::getRoundNo, round);
    }

    private void assertTransition(Rfq rfq, String from, String to) {
        try {
            stateMachineEngine.assertTransition(RFQ_SM, from, to);
        } catch (StateMachineException e) {
            throw new ProcurementException(ProcurementErrorCode.RFQ_STATE_INVALID,
                    "状态机 [" + RFQ_SM + "] 不允许 " + from + " → " + to + "：" + e.getMessage());
        }
    }

    private void assertQuoteTransition(String from, String to) {
        try {
            stateMachineEngine.assertTransition(QUOTE_SM, from, to);
        } catch (StateMachineException e) {
            throw new ProcurementException(ProcurementErrorCode.RFQ_QUOTE_STATE_INVALID,
                    "状态机 [" + QUOTE_SM + "] 不允许 " + from + " → " + to + "：" + e.getMessage());
        }
    }

    private void publishRfq(Rfq rfq, String eventType, BigDecimal amount, String reason, Long operatorId) {
        String r = operatorId == null ? reason : reason + ";operator=" + operatorId;
        eventBus.publish(ProcurementEvent.of(eventType, rfq.getTenantId(), rfq.getId(),
                rfq.getRfqStatus(), amount, r));
    }

    private void publishQuote(RfqQuote quote, String eventType, String reason, Long operatorId) {
        String r = operatorId == null ? reason : reason + ";operator=" + operatorId;
        eventBus.publish(ProcurementEvent.of(eventType, quote.getTenantId(), quote.getId(),
                quote.getQuoteStatus(), quote.getTotalAmount(), r));
    }

    private RfqDtos.View toView(Rfq rfq) {
        List<RfqDtos.ItemView> items = itemsOf(rfq.getTenantId(), rfq.getId()).stream()
                .map(i -> new RfqDtos.ItemView(i.getId(), i.getSku(), i.getItemName(), i.getQty(), i.getUom()))
                .toList();
        return new RfqDtos.View(rfq.getId(), rfq.getRfqNo(), rfq.getTitle(), rfq.getPrId(),
                rfq.getCurrencyCode(), rfq.getCurrentRound(), rfq.getDeadline(), rfq.getRfqStatus(),
                rfq.getAwardedQuoteId(), rfq.getAwardedSupplierId(), rfq.getAwardedAmount(),
                rfq.getPoId(), rfq.getCancelReason(), rfq.getRemark(), rfq.getCreatedAt(),
                items, supplierIdsOf(rfq.getTenantId(), rfq.getId()));
    }

    private RfqDtos.QuoteView toQuoteView(RfqQuote q) {
        List<RfqDtos.QuoteItemView> items = quoteItemsOf(q.getTenantId(), q.getId()).stream()
                .map(i -> new RfqDtos.QuoteItemView(i.getId(), i.getSku(), i.getItemName(), i.getQty(),
                        i.getUnitPrice(), i.getAmount(), i.getUom()))
                .toList();
        return new RfqDtos.QuoteView(q.getId(), q.getRfqId(), q.getRoundNo(), q.getSupplierId(),
                q.getTotalAmount(), q.getCurrencyCode(), q.getLeadDays(), q.getValidUntil(),
                q.getQuoteStatus(), q.getRevision(), q.getRemark(), q.getSubmittedAt(), items);
    }

    private static RfqDtos.CompareRow compareRow(Integer rank, RfqQuote q) {
        return new RfqDtos.CompareRow(rank, q.getId(), q.getSupplierId(), q.getTotalAmount(),
                q.getLeadDays(), q.getValidUntil(), q.getQuoteStatus(), q.getRevision());
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        String t = s.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }
}
