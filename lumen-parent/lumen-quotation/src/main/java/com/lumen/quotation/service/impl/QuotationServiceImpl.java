package com.lumen.quotation.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.finance.exception.FinanceException;
import com.lumen.finance.service.ExchangeRateService;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.quotation.QuotationErrorCode;
import com.lumen.quotation.QuotationException;
import com.lumen.quotation.dto.QuotationDtos;
import com.lumen.quotation.entity.BaseRate;
import com.lumen.quotation.entity.Inquiry;
import com.lumen.quotation.entity.Quotation;
import com.lumen.quotation.entity.QuotationItem;
import com.lumen.quotation.entity.Surcharge;
import com.lumen.quotation.event.QuotationEvent;
import com.lumen.quotation.mapper.BaseRateMapper;
import com.lumen.quotation.mapper.InquiryMapper;
import com.lumen.quotation.mapper.QuotationItemMapper;
import com.lumen.quotation.mapper.QuotationMapper;
import com.lumen.quotation.mapper.SurchargeMapper;
import com.lumen.quotation.service.CustomerCreditService;
import com.lumen.quotation.service.FeeRule;
import com.lumen.quotation.service.QuotationExpiryWriter;
import com.lumen.quotation.service.QuotationService;
import com.lumen.quotation.service.QuoteContext;
import com.lumen.quotation.service.QuotePipeline;
import com.lumen.quotation.service.QuoteResult;
import com.lumen.quotation.service.RateMatcher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/** 报价单服务实现. 状态常量与 V46 的 QUOTATION seed 逐字一致. */
@Slf4j
@Service
public class QuotationServiceImpl implements QuotationService {
    public static final String SM_QUOTATION = "QUOTATION";
    public static final String DRAFT = "DRAFT";
    public static final String PENDING_APPROVAL = "PENDING_APPROVAL";
    public static final String APPROVAL_REJECTED = "APPROVAL_REJECTED";
    public static final String APPROVED = "APPROVED";
    public static final String SENT = "SENT";
    public static final String VIEWED = "VIEWED";
    public static final String ACCEPTED = "ACCEPTED";
    public static final String REJECTED = "REJECTED";
    public static final String EXPIRED = "EXPIRED";
    public static final String WITHDRAWN = "WITHDRAWN";

    /** 4.60：门户可见的报价状态集合（内部态不暴露给客户）. */
    private static final java.util.Set<String> CUSTOMER_VISIBLE_STATUSES =
        java.util.Set.of(SENT, VIEWED, ACCEPTED, REJECTED, EXPIRED);
    public static final String CLOSED = "CLOSED";
    public static final String VOIDED = "VOIDED";

    private static final BigDecimal ZERO = BigDecimal.ZERO;

    private final QuotationMapper quotationMapper;
    private final QuotationItemMapper itemMapper;
    private final BaseRateMapper baseRateMapper;
    private final SurchargeMapper surchargeMapper;
    private final InquiryMapper inquiryMapper;
    private final NumberGenerator numberGenerator;
    private final QuotePipeline pipeline;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;
    private final ExchangeRateService exchangeRateService;
    private final CustomerCreditService creditService;
    private final QuotationExpiryWriter expiryWriter;
    private final BigDecimal marginFloor;

    public QuotationServiceImpl(QuotationMapper quotationMapper,
                                QuotationItemMapper itemMapper,
                                BaseRateMapper baseRateMapper,
                                SurchargeMapper surchargeMapper,
                                InquiryMapper inquiryMapper,
                                NumberGenerator numberGenerator,
                                QuotePipeline pipeline,
                                StateMachineEngine stateMachineEngine,
                                EventBus eventBus,
                                ExchangeRateService exchangeRateService,
                                CustomerCreditService creditService,
                                QuotationExpiryWriter expiryWriter,
                                @Value("${quotation.gross_margin_floor:0.08}") BigDecimal marginFloor) {
        this.quotationMapper = quotationMapper;
        this.itemMapper = itemMapper;
        this.baseRateMapper = baseRateMapper;
        this.surchargeMapper = surchargeMapper;
        this.inquiryMapper = inquiryMapper;
        this.numberGenerator = numberGenerator;
        this.pipeline = pipeline;
        this.stateMachineEngine = stateMachineEngine;
        this.eventBus = eventBus;
        this.exchangeRateService = exchangeRateService;
        this.creditService = creditService;
        this.expiryWriter = expiryWriter;
        this.marginFloor = marginFloor;
    }

    @Override
    public QuotationDtos.ComputeView compute(Long tenantId, QuotationDtos.ComputeRequest req) {
        if (req == null || req.inquiryId() == null) {
            throw new QuotationException(QuotationErrorCode.PARAM_INVALID, "inquiryId 必填");
        }
        Inquiry inquiry = inquiryMapper.selectById(req.inquiryId());
        if (inquiry == null || !Objects.equals(inquiry.getTenantId(), tenantId)) {
            throw new QuotationException(QuotationErrorCode.INQUIRY_NOT_FOUND);
        }
        String currency = req.currencyCode() == null || req.currencyCode().isBlank()
            ? "CNY" : req.currencyCode().trim().toUpperCase();
        BigDecimal discount = req.discountAmount() == null ? BigDecimal.ZERO : req.discountAmount();
        if (discount.signum() < 0) {
            throw new QuotationException(QuotationErrorCode.PARAM_INVALID, "折扣金额不能为负");
        }
        QuoteContext ctx = contextOf(tenantId, inquiry, currency, discount);
        List<FeeRule> rules = new ArrayList<>(loadRules(tenantId, inquiry.getEtd()));
        rules.addAll(requestRules(req.feeRules()));
        QuoteResult result = pipeline.compute(ctx, rules);
        List<QuotationDtos.ComputeLineView> lines = result.lines().stream()
            .map(l -> new QuotationDtos.ComputeLineView(l.feeType(), l.feeName(), l.feeCategory(),
                l.calcBasis(), l.qty(), l.unitPrice(), l.amount(), l.costAmount(), l.currencyCode(),
                l.rateSource(), l.supplierId()))
            .toList();
        return new QuotationDtos.ComputeView(lines, result.subtotalAmount(), result.discountAmount(),
            result.totalAmount(), result.costTotal(), result.grossProfit(), result.grossMarginPct(),
            result.rateSource(), result.needsApproval());
    }

    @Override
    @Transactional
    public QuotationDtos.View updateItems(Long tenantId, Long quotationId,
                                          QuotationDtos.UpdateItemsRequest req) {
        Quotation row = require(tenantId, quotationId);
        String status = row.getQuotationStatus();
        if (!DRAFT.equals(status) && !APPROVAL_REJECTED.equals(status)) {
            throw new QuotationException(QuotationErrorCode.STATE_TRANSITION_INVALID,
                "仅草稿或已驳回报价可编辑费用行");
        }
        if (req == null || req.items() == null || req.items().isEmpty()) {
            throw new QuotationException(QuotationErrorCode.EMPTY_ITEMS);
        }
        BigDecimal discount = req.discountAmount() == null
            ? nz(row.getDiscountAmount()) : req.discountAmount();
        if (discount.signum() < 0) {
            throw new QuotationException(QuotationErrorCode.PARAM_INVALID, "折扣金额不能为负");
        }
        discount = money(discount);
        String defaultCurrency = row.getCurrencyCode() == null || row.getCurrencyCode().isBlank()
            ? "CNY" : row.getCurrencyCode().trim().toUpperCase();
        List<QuotationItem> entities = new ArrayList<>();
        BigDecimal subtotal = BigDecimal.ZERO;
        BigDecimal costTotal = BigDecimal.ZERO;
        for (QuotationDtos.ItemRequest it : req.items()) {
            if (it == null || blank(it.feeType()) || blank(it.feeName()) || blank(it.calcBasis())
                || it.qty() == null || it.unitPrice() == null
                || it.qty().signum() < 0 || it.unitPrice().signum() < 0
                || (it.costAmount() != null && it.costAmount().signum() < 0)) {
                throw new QuotationException(QuotationErrorCode.PARAM_INVALID, "费用行字段不合法");
            }
            String feeType = it.feeType().trim();
            String feeName = it.feeName().trim();
            String feeCategory = blank(it.feeCategory()) ? null : it.feeCategory().trim();
            String calcBasis = it.calcBasis().trim();
            String currency = blank(it.currencyCode())
                ? defaultCurrency : it.currencyCode().trim().toUpperCase();
            if (feeType.length() > 32 || feeName.length() > 128
                || (feeCategory != null && feeCategory.length() > 32)
                || calcBasis.length() > 16 || currency.length() != 3) {
                throw new QuotationException(QuotationErrorCode.PARAM_INVALID, "费用行字段长度不合法");
            }
            BigDecimal amount = money(it.qty().multiply(it.unitPrice()));
            QuotationItem item = new QuotationItem();
            item.setTenantId(tenantId);
            item.setQuotationId(row.getId());
            item.setFeeType(feeType);
            item.setFeeName(feeName);
            item.setFeeCategory(feeCategory);
            item.setCalcBasis(calcBasis);
            item.setQty(it.qty());
            item.setUnitPrice(it.unitPrice());
            item.setAmount(amount);
            item.setCurrencyCode(currency);
            item.setCostAmount(it.costAmount() == null ? null : money(it.costAmount()));
            item.setRateSource("MANUAL");
            item.setMandatory(false);
            item.setTaxIncluded(false);
            entities.add(item);
            subtotal = subtotal.add(amount);
            if (item.getCostAmount() != null) costTotal = costTotal.add(item.getCostAmount());
        }
        subtotal = money(subtotal);
        BigDecimal total = money(subtotal.subtract(discount));
        if (total.signum() <= 0) {
            throw new QuotationException(QuotationErrorCode.QUOTATION_ZERO_PRICE);
        }
        BigDecimal cost = money(costTotal);
        BigDecimal grossProfit = money(total.subtract(cost));
        BigDecimal margin = grossProfit.divide(total, 4, java.math.RoundingMode.HALF_UP);

        itemMapper.delete(new LambdaQueryWrapper<QuotationItem>()
            .eq(QuotationItem::getTenantId, tenantId)
            .eq(QuotationItem::getQuotationId, row.getId()));
        for (QuotationItem item : entities) {
            itemMapper.insert(item);
        }

        row.setSubtotalAmount(subtotal);
        row.setDiscountAmount(discount);
        row.setTotalAmount(total);
        row.setCostTotal(cost);
        row.setGrossProfit(grossProfit);
        row.setGrossMarginPct(margin);
        int updated = quotationMapper.update(row, new LambdaUpdateWrapper<Quotation>()
            .eq(Quotation::getId, row.getId())
            .eq(Quotation::getTenantId, tenantId)
            .eq(Quotation::getQuotationStatus, status));
        if (updated == 0) {
            throw new QuotationException(QuotationErrorCode.STATE_TRANSITION_INVALID, "并发冲突");
        }
        return toView(row);
    }

    @Override
    @Transactional
    public QuotationDtos.View createDraft(Long tenantId, Long salesId, QuotationDtos.CreateDraftRequest req) {
        if (req == null || req.inquiryId() == null) {
            throw new QuotationException(QuotationErrorCode.PARAM_INVALID);
        }
        Inquiry inquiry = inquiryMapper.selectById(req.inquiryId());
        if (inquiry == null || !Objects.equals(inquiry.getTenantId(), tenantId)) {
            throw new QuotationException(QuotationErrorCode.INQUIRY_NOT_FOUND);
        }
        String currency = req.currencyCode() == null ? "CNY" : req.currencyCode();
        QuoteContext ctx = contextOf(tenantId, inquiry, currency, req.discountAmount());

        List<FeeRule> rules = new ArrayList<>(loadRules(tenantId, inquiry.getEtd()));
        rules.addAll(requestRules(req.feeRules()));
        QuoteResult result = pipeline.compute(ctx, rules);

        Quotation row = new Quotation();
        row.setTenantId(tenantId);
        row.setQuotationNo(numberGenerator.generate("QT"));
        row.setInquiryId(inquiry.getId());
        row.setCustomerId(inquiry.getCustomerId());
        row.setSalesId(salesId);
        row.setTitle(req.title());
        row.setQuotationVersion(1);
        row.setType(inquiry.getType());
        row.setOriginPort(inquiry.getOriginPort());
        row.setDestPort(inquiry.getDestPort());
        row.setTradeDirection(inquiry.getTradeDirection());
        row.setIncoterms(inquiry.getIncoterms());
        row.setServiceType(inquiry.getServiceType());
        row.setEtd(inquiry.getEtd());
        row.setEta(inquiry.getEta());
        row.setContainerType(inquiry.getContainerType());
        row.setContainerQty(inquiry.getContainerQty());
        row.setSubtotalAmount(result.subtotalAmount());
        row.setDiscountAmount(result.discountAmount());
        row.setTotalAmount(result.totalAmount());
        row.setCostTotal(result.costTotal());
        row.setGrossProfit(result.grossProfit());
        row.setGrossMarginPct(result.grossMarginPct());
        row.setCurrencyCode(currency);
        row.setValidDays(req.validDays() == null ? 7 : req.validDays());
        row.setFxFrom(currency);
        row.setFxTo(currency);
        row.setRateSource(result.rateSource());
        row.setApprovalStatus(DRAFT);
        row.setQuotationStatus(DRAFT);
        quotationMapper.insert(row);

        for (QuoteLineView line : toLines(result)) {
            QuotationItem item = new QuotationItem();
            item.setTenantId(tenantId);
            item.setQuotationId(row.getId());
            item.setFeeType(line.feeType());
            item.setFeeName(line.feeName());
            item.setFeeCategory(line.feeCategory());
            item.setCalcBasis(line.calcBasis());
            item.setQty(line.qty());
            item.setUnitPrice(line.unitPrice());
            item.setAmount(line.amount());
            item.setCurrencyCode(line.currencyCode());
            item.setSupplierId(line.supplierId());
            item.setCostAmount(line.costAmount());
            item.setRateSource(line.rateSource());
            item.setMandatory(false);
            item.setTaxIncluded(false);
            itemMapper.insert(item);
        }
        return toView(row);
    }

    @Override
    @Transactional
    public QuotationDtos.View submit(Long tenantId, Long quotationId) {
        Quotation row = require(tenantId, quotationId);
        String from = row.getQuotationStatus();
        if (APPROVAL_REJECTED.equals(from)) {
            // 4.62：主管驳回后修正费用行 → 重提（状态机 resubmit）
            transition(row, APPROVAL_REJECTED, PENDING_APPROVAL, r -> {
                r.setSubmittedAt(LocalDateTime.now());
                r.setApprovalStatus(PENDING_APPROVAL);
            });
        } else {
            if (!DRAFT.equals(from)) {
                throw new QuotationException(QuotationErrorCode.STATE_TRANSITION_INVALID,
                    String.format("期望状态 DRAFT/APPROVAL_REJECTED，实际 %s", from));
            }
            boolean needsApproval = row.getGrossMarginPct() != null
                && row.getGrossMarginPct().compareTo(marginFloor) < 0;
            String target = needsApproval ? PENDING_APPROVAL : APPROVED;
            transition(row, DRAFT, target, r -> {
                r.setSubmittedAt(LocalDateTime.now());
                r.setApprovalStatus(needsApproval ? PENDING_APPROVAL : APPROVED);
            });
        }
        publish(row, QuotationEvent.SUBMITTED, null);
        return toView(row);
    }

    @Override
    @Transactional
    public QuotationDtos.View approve(Long tenantId, Long quotationId, Long approverId, String role) {
        requireSupervisor(role);
        Quotation row = require(tenantId, quotationId);
        transition(row, PENDING_APPROVAL, APPROVED, r -> {
            r.setApprovalStatus(APPROVED);
            r.setApprovedBy(approverId);
            r.setApprovedAt(LocalDateTime.now());
        });
        publish(row, QuotationEvent.APPROVED, null);
        return toView(row);
    }

    @Override
    @Transactional
    public QuotationDtos.View rejectBySupervisor(Long tenantId, Long quotationId, Long approverId,
                                                 String role, QuotationDtos.RejectRequest request) {
        requireSupervisor(role);
        if (request == null || request.reason() == null || request.reason().isBlank()) {
            throw new QuotationException(QuotationErrorCode.PARAM_INVALID, "驳回理由必填");
        }
        Quotation row = require(tenantId, quotationId);
        transition(row, PENDING_APPROVAL, APPROVAL_REJECTED, r -> {
            r.setApprovalStatus("REJECTED");
            r.setApprovedBy(approverId);
            r.setApprovedAt(LocalDateTime.now());
            r.setApprovalRejectReason(request.reason());
        });
        publish(row, QuotationEvent.REJECTED, request.reason());
        return toView(row);
    }

    @Override
    @Transactional
    public QuotationDtos.View send(Long tenantId, Long quotationId) {
        Quotation row = require(tenantId, quotationId);
        LocalDate asOf = row.getEtd() != null ? row.getEtd() : LocalDate.now();
        BigDecimal rate;
        if (sameCurrency(row.getFxFrom(), row.getFxTo())) {
            rate = BigDecimal.ONE; // 同币种不查汇率表，避免无种子时误报
        } else {
            try {
                rate = exchangeRateService.getRate(row.getFxFrom(), row.getFxTo(), asOf);
            } catch (FinanceException e) {
                throw new QuotationException(QuotationErrorCode.FX_RATE_MISSING,
                    "汇率缺失: " + row.getFxFrom() + "->" + row.getFxTo() + " as of " + asOf);
            }
            if (rate == null || rate.signum() <= 0) {
                throw new QuotationException(QuotationErrorCode.FX_RATE_MISSING);
            }
        }
        // 授信初评：与状态更新同事务，send 失败时占用自动回滚
        boolean creditHeld = creditService.isEnabled() && row.getCustomerId() != null;
        BigDecimal holdAmount = row.getTotalAmount() == null ? BigDecimal.ZERO : row.getTotalAmount();
        if (creditHeld) {
            creditService.hold(tenantId, row.getCustomerId(), holdAmount);
        }
        LocalDateTime now = LocalDateTime.now();
        transition(row, APPROVED, SENT, r -> {
            r.setLockedFxRate(rate);
            r.setLockRateDate(asOf);
            r.setPriceLockedAt(now);
            r.setValidUntil(now.plusDays(r.getValidDays() == null ? 7 : r.getValidDays()));
            r.setSentAt(now);
            r.setCreditHoldAmount(creditHeld ? holdAmount : BigDecimal.ZERO);
        });
        publish(row, QuotationEvent.ISSUED, null);
        return toView(row);
    }

    @Override
    @Transactional
    public QuotationDtos.View withdraw(Long tenantId, Long quotationId) {
        Quotation row = require(tenantId, quotationId);
        String from = row.getQuotationStatus();
        if (!SENT.equals(from) && !VIEWED.equals(from)) {
            throw new QuotationException(QuotationErrorCode.STATE_TRANSITION_INVALID);
        }
        transition(row, from, WITHDRAWN, r -> {});
        releaseHold(row);
        publish(row, QuotationEvent.WITHDRAWN, null);
        return toView(row);
    }

    @Override
    public QuotationDtos.View get(Long tenantId, Long quotationId) {
        return toView(require(tenantId, quotationId));
    }

    @Override
    public QuotationDtos.View getOwned(Long tenantId, Long quotationId, Long customerId) {
        return toView(requireOwned(tenantId, quotationId, customerId));
    }

    @Override
    public List<QuotationDtos.View> list(Long tenantId, String status, Long customerId) {
        var q = new LambdaQueryWrapper<Quotation>().eq(Quotation::getTenantId, tenantId);
        if (status != null && !status.isBlank()) q.eq(Quotation::getQuotationStatus, status);
        if (customerId != null) q.eq(Quotation::getCustomerId, customerId);
        q.orderByDesc(Quotation::getId);
        return quotationMapper.selectList(q).stream().map(this::toView).toList();
    }

    @Override
    public QuotationDtos.View getVisibleOwned(Long tenantId, Long quotationId, Long customerId) {
        Quotation row = requireOwned(tenantId, quotationId, customerId);
        if (!CUSTOMER_VISIBLE_STATUSES.contains(row.getQuotationStatus())) {
            throw new QuotationException(QuotationErrorCode.QUOTATION_NOT_FOUND);
        }
        return toView(row);
    }

    @Override
    public List<QuotationDtos.View> listForCustomer(Long tenantId, Long customerId, String status) {
        if (tenantId == null || customerId == null) {
            return List.of();
        }
        // 客户只能看到已发出的报价；草稿/待审批/已批准/审批驳回/已撤回属内部态，不暴露。
        var q = new LambdaQueryWrapper<Quotation>()
            .eq(Quotation::getTenantId, tenantId)
            .eq(Quotation::getCustomerId, customerId);
        if (status != null && !status.isBlank()) {
            if (!CUSTOMER_VISIBLE_STATUSES.contains(status)) {
                return List.of();
            }
            q.eq(Quotation::getQuotationStatus, status);
        } else {
            q.in(Quotation::getQuotationStatus, CUSTOMER_VISIBLE_STATUSES);
        }
        q.orderByDesc(Quotation::getId);
        return quotationMapper.selectList(q).stream().map(this::toView).toList();
    }

    @Override
    @Transactional
    public QuotationDtos.View markViewed(Long tenantId, Long quotationId, Long customerId) {
        Quotation row = requireOwned(tenantId, quotationId, customerId);
        String from = row.getQuotationStatus();
        if (!SENT.equals(from)) {
            throw new QuotationException(QuotationErrorCode.STATE_TRANSITION_INVALID);
        }
        transition(row, from, VIEWED, r -> r.setViewedAt(LocalDateTime.now()));
        return toView(row);
    }

    @Override
    @Transactional
    public QuotationDtos.View accept(Long tenantId, Long quotationId, Long customerId) {
        Quotation row = requireOwned(tenantId, quotationId, customerId);
        String from = row.getQuotationStatus();
        if (!SENT.equals(from) && !VIEWED.equals(from)) {
            throw new QuotationException(QuotationErrorCode.STATE_TRANSITION_INVALID);
        }
        if (row.getValidUntil() != null && LocalDateTime.now().isAfter(row.getValidUntil())) {
            // 必须先提交 EXPIRED，再抛 410；同一事务里抛异常会把状态回滚掉
            expiryWriter.expire(tenantId, quotationId);
            throw new QuotationException(QuotationErrorCode.QUOTATION_EXPIRED);
        }
        transition(row, from, ACCEPTED, r -> r.setAcceptedAt(LocalDateTime.now()));
        publish(row, QuotationEvent.ACCEPTED, null);
        return toView(row);
    }

    @Override
    @Transactional
    public QuotationDtos.View rejectByCustomer(Long tenantId, Long quotationId, Long customerId, String reason) {
        Quotation row = requireOwned(tenantId, quotationId, customerId);
        String from = row.getQuotationStatus();
        if (!SENT.equals(from) && !VIEWED.equals(from)) {
            throw new QuotationException(QuotationErrorCode.STATE_TRANSITION_INVALID);
        }
        transition(row, from, REJECTED, r -> r.setRejectedAt(LocalDateTime.now()));
        releaseHold(row);
        publish(row, QuotationEvent.REJECTED, reason);
        return toView(row);
    }

    @Override
    @Transactional
    public void expire(Long tenantId, Long quotationId) {
        Quotation row = require(tenantId, quotationId);
        String from = row.getQuotationStatus();
        if (!SENT.equals(from) && !VIEWED.equals(from)) {
            throw new QuotationException(QuotationErrorCode.STATE_TRANSITION_INVALID);
        }
        transition(row, from, EXPIRED, r -> r.setExpiresAt(LocalDateTime.now()));
        releaseHold(row);
        publish(row, QuotationEvent.EXPIRED, "SLA 扫描");
    }

    @Override
    @Transactional
    public void markConverted(Long tenantId, Long quotationId, Long orderId) {
        Quotation row = require(tenantId, quotationId);
        if (!ACCEPTED.equals(row.getQuotationStatus())) {
            throw new QuotationException(QuotationErrorCode.STATE_TRANSITION_INVALID);
        }
        int n = quotationMapper.update(null, new LambdaUpdateWrapper<Quotation>()
            .set(Quotation::getConvertedOrderId, orderId)
            .set(Quotation::getConvertedAt, LocalDateTime.now())
            .eq(Quotation::getId, quotationId)
            .eq(Quotation::getTenantId, tenantId)
            .isNull(Quotation::getConvertedOrderId));
        if (n == 0) {
            Long existing = quotationMapper.selectById(quotationId).getConvertedOrderId();
            if (!Objects.equals(existing, orderId)) {
                throw new QuotationException(QuotationErrorCode.ALREADY_CONVERTED);
            }
        }
    }

    @Override
    public int recalculateByCurrency(String fromCurrency, String toCurrency) {
        if (fromCurrency == null || toCurrency == null || fromCurrency.equals(toCurrency)) return 0;
        Long previous = TenantContext.get();
        int changed = 0;
        try {
            for (Long tenantId : List.of(1L)) {
                TenantContext.set(tenantId);
                BigDecimal newRate;
                try {
                    newRate = exchangeRateService.getRate(fromCurrency, toCurrency, LocalDate.now());
                } catch (FinanceException e) {
                    log.warn("fx.rateChanged ignored: no rate for {}->{}", fromCurrency, toCurrency);
                    continue;
                }
                if (newRate == null || newRate.signum() <= 0) continue;
                List<Quotation> candidates = quotationMapper.selectList(new LambdaQueryWrapper<Quotation>()
                    .eq(Quotation::getTenantId, tenantId)
                    .eq(Quotation::getFxFrom, fromCurrency)
                    .eq(Quotation::getFxTo, toCurrency)
                    .in(Quotation::getQuotationStatus, DRAFT, PENDING_APPROVAL,
                        APPROVAL_REJECTED, APPROVED));
                for (Quotation row : candidates) {
                    String status = row.getQuotationStatus();
                    if (!DRAFT.equals(status) && !PENDING_APPROVAL.equals(status)
                        && !APPROVAL_REJECTED.equals(status) && !APPROVED.equals(status)) continue;
                    BigDecimal old = row.getQuoteFxRate();
                    BigDecimal factor = (old == null || old.signum() <= 0)
                        ? newRate : newRate.divide(old, 12, java.math.RoundingMode.HALF_UP);
                    rescaleAmounts(row, factor);
                    row.setQuoteFxRate(newRate);
                    int updated = quotationMapper.update(row, new LambdaUpdateWrapper<Quotation>()
                        .eq(Quotation::getId, row.getId())
                        .eq(Quotation::getQuotationStatus, status));
                    if (updated > 0) changed++;
                }
            }
        } finally {
            TenantContext.clear();
            if (previous != null) TenantContext.set(previous);
        }
        return changed;
    }

    private static void rescaleAmounts(Quotation row, BigDecimal factor) {
        row.setSubtotalAmount(money(nz(row.getSubtotalAmount()).multiply(factor)));
        row.setDiscountAmount(money(nz(row.getDiscountAmount()).multiply(factor)));
        row.setTotalAmount(money(nz(row.getTotalAmount()).multiply(factor)));
        row.setCostTotal(money(nz(row.getCostTotal()).multiply(factor)));
        row.setGrossProfit(money(nz(row.getGrossProfit()).multiply(factor)));
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private static BigDecimal nz(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    // ---------------- internal ----------------

    private void requireSupervisor(String role) {
        if (!"order_supervisor".equals(role)) {
            throw new QuotationException(QuotationErrorCode.FORBIDDEN, "只有主管可审批报价");
        }
    }

    private Quotation require(Long tenantId, Long quotationId) {
        Quotation row = quotationMapper.selectById(quotationId);
        if (row == null || !Objects.equals(row.getTenantId(), tenantId)) {
            throw new QuotationException(QuotationErrorCode.QUOTATION_NOT_FOUND);
        }
        return row;
    }

    private Quotation requireOwned(Long tenantId, Long quotationId, Long customerId) {
        Quotation row = require(tenantId, quotationId);
        // 门户端客户归属是硬边界：MP 租户拦截器只保证 tenant 隔离，不保证 customer 隔离
        if (customerId == null || !Objects.equals(row.getCustomerId(), customerId)) {
            throw new QuotationException(QuotationErrorCode.FORBIDDEN);
        }
        return row;
    }

    private void transition(Quotation row, String from, String to, Consumer<Quotation> mutate) {
        if (!from.equals(row.getQuotationStatus())) {
            throw new QuotationException(QuotationErrorCode.STATE_TRANSITION_INVALID,
                String.format("期望状态 %s，实际 %s", from, row.getQuotationStatus()));
        }
        if (!stateMachineEngine.allowedNext(SM_QUOTATION, from).contains(to)) {
            throw new QuotationException(QuotationErrorCode.STATE_TRANSITION_INVALID,
                String.format("状态机 %s 不允许 %s → %s", SM_QUOTATION, from, to));
        }
        mutate.accept(row);
        row.setQuotationStatus(to);
        var wrapper = new LambdaUpdateWrapper<Quotation>()
            .eq(Quotation::getId, row.getId())
            .eq(Quotation::getQuotationStatus, from);
        if (quotationMapper.update(row, wrapper) == 0) {
            throw new QuotationException(QuotationErrorCode.STATE_TRANSITION_INVALID, "并发冲突");
        }
    }

    private void releaseHold(Quotation row) {
        if (row.getCreditHoldAmount() != null && row.getCreditHoldAmount().signum() > 0
            && row.getCustomerId() != null) {
            creditService.release(row.getTenantId(), row.getCustomerId(), row.getCreditHoldAmount());
        }
    }

    private void publish(Quotation row, String eventType, String reason) {
        eventBus.publish(QuotationEvent.of(eventType, row.getTenantId(), row.getId(),
            row.getInquiryId(), row.getCustomerId(), reason));
    }

    private static QuoteContext contextOf(Long tenantId, Inquiry inquiry, String currency,
                                          BigDecimal discount) {
        return new QuoteContext(tenantId, inquiry.getCustomerId(), currency,
            inquiry.getEtd(), inquiry.getOriginPort(), inquiry.getDestPort(),
            inquiry.getContainerType(), inquiry.getContainerQty(), inquiry.getTotalQty(),
            inquiry.getTotalWeightKg(), inquiry.getTotalVolumeCbm(), discount);
    }

    private static List<FeeRule> requestRules(List<QuotationDtos.FeeRuleRequest> requests) {
        if (requests == null) return List.of();
        return requests.stream()
            .map(r -> new FeeRule(r.feeType(), r.feeName(), r.feeCategory(), r.calcBasis(),
                r.unitPrice(), r.costUnitPrice(), r.currencyCode(), r.rateSource(),
                r.validFrom(), r.supplierId()))
            .toList();
    }

    private List<FeeRule> loadRules(Long tenantId, LocalDate etd) {
        List<FeeRule> rules = new ArrayList<>();
        for (BaseRate r : baseRateMapper.selectList(new LambdaQueryWrapper<BaseRate>()
            .eq(BaseRate::getTenantId, tenantId))) {
            if (r.getValidFrom() != null && etd != null && r.getValidFrom().isAfter(etd)) continue;
            String basis = r.getContainerType() == null ? "TICKET" : "CONTAINER";
            rules.add(new FeeRule(r.getRateType() + ":" + r.getContainerType(), r.getRateType(),
                "BASE", basis, r.getBasePrice(), null, r.getCurrencyCode(),
                r.getContractNo() == null ? RateMatcher.PUBLIC : RateMatcher.CONTRACT,
                r.getValidFrom(), null));
        }
        for (Surcharge s : surchargeMapper.selectList(new LambdaQueryWrapper<Surcharge>()
            .eq(Surcharge::getTenantId, tenantId))) {
            if (s.getValidFrom() != null && etd != null && s.getValidFrom().isAfter(etd)) continue;
            String basis = switch (s.getCalcType() == null ? "FIXED" : s.getCalcType().toUpperCase()) {
                case "PERCENT" -> "PERCENT";
                case "PER_CONTAINER" -> "CONTAINER";
                default -> "TICKET";
            };
            rules.add(new FeeRule(s.getSurchargeCode(), s.getName(), "SURCHARGE", basis,
                s.getAmount(), null, s.getCurrencyCode(), RateMatcher.PUBLIC,
                s.getValidFrom(), null));
        }
        return rules;
    }

    private static boolean sameCurrency(String from, String to) {
        return from != null && from.equals(to);
    }

    private List<QuoteLineView> toLines(QuoteResult result) {
        return result.lines().stream()
            .map(l -> new QuoteLineView(l.feeType(), l.feeName(), l.feeCategory(), l.calcBasis(),
                l.qty(), l.unitPrice(), l.amount(), l.costAmount(), l.currencyCode(),
                l.rateSource(), l.supplierId()))
            .toList();
    }

    /** 内部中间产物，避免 DTO 反向依赖计算引擎. */
    private record QuoteLineView(String feeType, String feeName, String feeCategory, String calcBasis,
                                 BigDecimal qty, BigDecimal unitPrice, BigDecimal amount,
                                 BigDecimal costAmount, String currencyCode, String rateSource,
                                 Long supplierId) {}

    private QuotationDtos.View toView(Quotation row) {
        List<QuotationDtos.ItemView> items = itemMapper.selectList(new LambdaQueryWrapper<QuotationItem>()
            .eq(QuotationItem::getTenantId, row.getTenantId())
            .eq(QuotationItem::getQuotationId, row.getId())
            .orderByAsc(QuotationItem::getId)).stream()
            .map(i -> new QuotationDtos.ItemView(i.getId(), i.getFeeType(), i.getFeeName(),
                i.getFeeCategory(), i.getCalcBasis(), i.getQty(), i.getUnitPrice(), i.getAmount(),
                i.getCostAmount(), i.getCurrencyCode(), i.getRateSource())).toList();
        return new QuotationDtos.View(row.getId(), row.getTenantId(), row.getQuotationNo(),
            row.getInquiryId(), row.getCustomerId(), row.getQuotationStatus(), row.getApprovalStatus(),
            row.getSubtotalAmount(), row.getDiscountAmount(), row.getTotalAmount(), row.getCostTotal(),
            row.getGrossProfit(), row.getGrossMarginPct(), row.getCurrencyCode(), row.getValidUntil(),
            row.getLockedFxRate(), row.getLockRateDate(), row.getPriceLockedAt(),
            row.getConvertedOrderId(), items);
    }
}
