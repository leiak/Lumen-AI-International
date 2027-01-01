package com.lumen.quotation.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.quotation.QuotationErrorCode;
import com.lumen.quotation.QuotationException;
import com.lumen.quotation.dto.InquiryDtos;
import com.lumen.quotation.entity.Inquiry;
import com.lumen.quotation.entity.InquiryCargo;
import com.lumen.quotation.event.InquiryAcceptedEvent;
import com.lumen.quotation.event.InquiryAssignedEvent;
import com.lumen.quotation.event.InquiryExpiredEvent;
import com.lumen.quotation.mapper.InquiryCargoMapper;
import com.lumen.quotation.mapper.InquiryMapper;
import com.lumen.quotation.service.InquiryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/** 询价单服务实现. 状态常量与 V46 的 INQUIRY seed 逐字一致. */
@Service
@RequiredArgsConstructor
public class InquiryServiceImpl implements InquiryService {
    public static final String SM_INQUIRY = "INQUIRY";
    public static final String PENDING_ASSIGN = "PENDING_ASSIGN";
    public static final String ASSIGNED = "ASSIGNED";
    public static final String QUOTING = "QUOTING";
    public static final String QUOTED = "QUOTED";
    public static final String ACCEPTED = "ACCEPTED";
    public static final String REJECTED = "REJECTED";
    public static final String EXPIRED = "EXPIRED";
    public static final String WITHDRAWN = "WITHDRAWN";

    private static final int SLA_NORMAL_HOURS = 3;
    private static final int SLA_URGENT_HOURS = 2;

    private final InquiryMapper inquiryMapper;
    private final InquiryCargoMapper cargoMapper;
    private final NumberGenerator numberGenerator;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;

    @Override
    @Transactional
    public InquiryDtos.View create(Long tenantId, InquiryDtos.CreateRequest req) {
        if (req == null) {
            throw new QuotationException(QuotationErrorCode.PARAM_INVALID, "请求为空");
        }
        if (req.customerId() == null
            && (isBlank(req.contactName()) || isBlank(req.contactPhone()))) {
            throw new QuotationException(QuotationErrorCode.PARAM_INVALID, "匿名询价必须填写联系人与电话");
        }
        if (req.cargoReadyDate() != null && req.cargoReadyDate().isBefore(LocalDate.now())) {
            throw new QuotationException(QuotationErrorCode.PARAM_INVALID, "货物备妥日期不能早于今天");
        }

        LocalDateTime now = LocalDateTime.now();
        Inquiry row = new Inquiry();
        row.setTenantId(tenantId);
        row.setInquiryNo(numberGenerator.generate("INQ"));
        row.setType(req.type());
        row.setCustomerId(req.customerId());
        row.setContactName(req.contactName());
        row.setContactPhone(req.contactPhone());
        row.setSource(req.source());
        row.setOriginPort(req.originPort());
        row.setDestPort(req.destPort());
        row.setTradeDirection(req.tradeDirection());
        row.setIncoterms(req.incoterms());
        row.setServiceType(req.serviceType());
        row.setEtd(req.etd());
        row.setEta(req.eta());
        row.setCargoReadyDate(req.cargoReadyDate());
        row.setTransitDays(req.transitDays());
        row.setTotalQty(nz(req.totalQty()));
        row.setTotalWeightKg(nz(req.totalWeightKg()));
        row.setTotalVolumeCbm(nz(req.totalVolumeCbm()));
        row.setContainerQty(req.containerQty() == null ? 0 : req.containerQty());
        row.setContainerType(req.containerType());
        row.setInsuranceFlag(req.insuranceFlag());
        row.setCustomsFlag(req.customsFlag());
        row.setTruckingFlag(req.truckingFlag());
        row.setDeliveryFlag(req.deliveryFlag());
        row.setWarehouseFlag(req.warehouseFlag());
        row.setPackingFlag(req.packingFlag());
        row.setSpecialRequirement(req.specialRequirement());
        row.setInquiryStatus(PENDING_ASSIGN);
        row.setUrgentFlag(Boolean.TRUE.equals(req.urgentFlag()));
        int hours = Boolean.TRUE.equals(req.urgentFlag()) ? SLA_URGENT_HOURS : SLA_NORMAL_HOURS;
        row.setSlaDueAt(now.plusHours(hours));
        row.setRemark(req.remark());
        inquiryMapper.insert(row);

        if (req.cargo() != null) {
            for (InquiryDtos.CargoRequest c : req.cargo()) {
                InquiryCargo cargo = new InquiryCargo();
                cargo.setTenantId(tenantId);
                cargo.setInquiryId(row.getId());
                cargo.setCargoNameCn(c.cargoNameCn());
                cargo.setCargoNameEn(c.cargoNameEn());
                cargo.setHsCode(c.hsCode());
                cargo.setPkgType(c.pkgType());
                cargo.setQty(nz(c.qty()));
                cargo.setUnit(c.unit());
                cargo.setWeightKg(nz(c.weightKg()));
                cargo.setVolumeCbm(nz(c.volumeCbm()));
                cargo.setLengthCm(c.lengthCm());
                cargo.setWidthCm(c.widthCm());
                cargo.setHeightCm(c.heightCm());
                cargo.setStackable(Boolean.TRUE.equals(c.stackable()));
                cargo.setCargoValue(c.cargoValue());
                cargo.setCurrencyCode(c.currencyCode());
                cargo.setRemark(c.remark());
                cargoMapper.insert(cargo);
            }
        }
        return toView(row);
    }

    @Override
    public InquiryDtos.View get(Long tenantId, Long inquiryId) {
        Inquiry row = inquiryMapper.selectById(inquiryId);
        if (row == null || !Objects.equals(row.getTenantId(), tenantId)) {
            throw new QuotationException(QuotationErrorCode.INQUIRY_NOT_FOUND);
        }
        return toView(row);
    }

    @Override
    public InquiryDtos.View getOwned(Long tenantId, Long inquiryId, Long customerId) {
        Inquiry row = inquiryMapper.selectById(inquiryId);
        if (row == null || !Objects.equals(row.getTenantId(), tenantId)) {
            throw new QuotationException(QuotationErrorCode.INQUIRY_NOT_FOUND);
        }
        // 门户端客户归属是硬边界：租户隔离不保证 customer 隔离（与 Quotation requireOwned 同口径）
        if (customerId == null || !Objects.equals(row.getCustomerId(), customerId)) {
            throw new QuotationException(QuotationErrorCode.FORBIDDEN);
        }
        return toView(row);
    }

    @Override
    public List<InquiryDtos.View> list(Long tenantId, String status, Long customerId) {
        var q = new LambdaQueryWrapper<Inquiry>().eq(Inquiry::getTenantId, tenantId);
        if (status != null && !status.isBlank()) q.eq(Inquiry::getInquiryStatus, status);
        if (customerId != null) q.eq(Inquiry::getCustomerId, customerId);
        q.orderByDesc(Inquiry::getId);
        return inquiryMapper.selectList(q).stream().map(this::toView).toList();
    }

    // ---- 状态流转: 合法性以 t_state_transition 为准，写操作一律 CAS ----

    @Override
    public void assign(Long tenantId, Long inquiryId, Long salesId) {
        Inquiry row = require(tenantId, inquiryId);
        LocalDateTime now = LocalDateTime.now();
        long hours = Boolean.TRUE.equals(row.getUrgentFlag()) ? SLA_URGENT_HOURS : SLA_NORMAL_HOURS;
        transition(row, PENDING_ASSIGN, ASSIGNED, r -> {
            r.setAssignedSalesId(salesId);
            r.setAssignedAt(now);
            r.setSlaDueAt(now.plusHours(hours));
        });
        eventBus.publish(new InquiryAssignedEvent(tenantId, inquiryId, salesId, row.getSlaDueAt()));
    }

    @Override
    public void accept(Long tenantId, Long inquiryId) {
        Inquiry row = require(tenantId, inquiryId);
        Long salesId = row.getAssignedSalesId();
        transition(row, ASSIGNED, QUOTING, r -> {});
        eventBus.publish(new InquiryAcceptedEvent(tenantId, inquiryId, salesId));
    }

    @Override
    public void forward(Long tenantId, Long inquiryId, String actorRole) {
        if (!"order_supervisor".equals(actorRole)) {
            throw new QuotationException(QuotationErrorCode.FORBIDDEN, "只有主管可转派询价");
        }
        Inquiry row = require(tenantId, inquiryId);
        transition(row, ASSIGNED, PENDING_ASSIGN, r -> {
            r.setAssignedSalesId(null);
            r.setAssignedAt(null);
        });
    }

    @Override
    public void withdraw(Long tenantId, Long inquiryId) {
        Inquiry row = require(tenantId, inquiryId);
        transition(row, PENDING_ASSIGN, WITHDRAWN, r -> {});
    }

    @Override
    public void markQuoted(Long tenantId, Long inquiryId, Long quotationId) {
        Inquiry row = require(tenantId, inquiryId);
        transition(row, QUOTING, QUOTED, r -> {
            if (r.getRespondedAt() == null) r.setRespondedAt(LocalDateTime.now());
        });
    }

    @Override
    public void acceptQuotation(Long tenantId, Long inquiryId, Long quotationId) {
        Inquiry row = require(tenantId, inquiryId);
        transition(row, QUOTED, ACCEPTED, r -> r.setAcceptedQuotationId(quotationId));
    }

    @Override
    public void reject(Long tenantId, Long inquiryId) {
        Inquiry row = require(tenantId, inquiryId);
        transition(row, QUOTED, REJECTED, r -> {});
    }

    @Override
    public void expire(Long tenantId, Long inquiryId) {
        Inquiry row = require(tenantId, inquiryId);
        String from = row.getInquiryStatus();
        if (!QUOTING.equals(from) && !QUOTED.equals(from)) {
            throw new QuotationException(QuotationErrorCode.STATE_TRANSITION_INVALID);
        }
        long overdue = 0L;
        if (row.getSlaDueAt() != null) {
            overdue = Math.max(0L, java.time.Duration.between(row.getSlaDueAt(), LocalDateTime.now()).toMinutes());
        }
        transition(row, from, EXPIRED, r -> {});
        eventBus.publish(new InquiryExpiredEvent(tenantId, inquiryId, overdue));
    }

    private Inquiry require(Long tenantId, Long inquiryId) {
        Inquiry row = inquiryMapper.selectById(inquiryId);
        if (row == null || !Objects.equals(row.getTenantId(), tenantId)) {
            throw new QuotationException(QuotationErrorCode.INQUIRY_NOT_FOUND);
        }
        return row;
    }

    private void transition(Inquiry row, String from, String to, java.util.function.Consumer<Inquiry> mutate) {
        if (!from.equals(row.getInquiryStatus())) {
            throw new QuotationException(QuotationErrorCode.STATE_TRANSITION_INVALID,
                String.format("期望状态 %s，实际 %s", from, row.getInquiryStatus()));
        }
        if (!stateMachineEngine.allowedNext(SM_INQUIRY, from).contains(to)) {
            throw new QuotationException(QuotationErrorCode.STATE_TRANSITION_INVALID,
                String.format("状态机 %s 不允许 %s → %s", SM_INQUIRY, from, to));
        }
        mutate.accept(row);
        row.setInquiryStatus(to);
        var wrapper = new LambdaUpdateWrapper<Inquiry>()
            .eq(Inquiry::getId, row.getId())
            .eq(Inquiry::getInquiryStatus, from);
        int updated = inquiryMapper.update(row, wrapper);
        if (updated == 0) {
            throw new QuotationException(QuotationErrorCode.STATE_TRANSITION_INVALID, "并发冲突，状态已被他人修改");
        }
    }

    private InquiryDtos.View toView(Inquiry row) {
        List<InquiryCargo> cargo = cargoMapper.selectList(new LambdaQueryWrapper<InquiryCargo>()
            .eq(InquiryCargo::getTenantId, row.getTenantId())
            .eq(InquiryCargo::getInquiryId, row.getId()));
        List<InquiryDtos.CargoView> cargoViews = cargo.stream().map(c ->
            new InquiryDtos.CargoView(c.getId(), c.getCargoNameCn(), c.getCargoNameEn(),
                c.getHsCode(), c.getPkgType(), c.getQty(), c.getUnit(), c.getWeightKg(),
                c.getVolumeCbm(), c.getCargoValue(), c.getCurrencyCode(), c.getRemark())).toList();
        return new InquiryDtos.View(row.getId(), row.getTenantId(), row.getInquiryNo(),
            row.getInquiryStatus(), row.getCustomerId(), row.getContactName(), row.getContactPhone(),
            row.getOriginPort(), row.getDestPort(), row.getEtd(), row.getCargoReadyDate(),
            row.getUrgentFlag(), row.getSlaDueAt(), row.getRespondedAt(), row.getAssignedSalesId(),
            row.getAcceptedQuotationId(), row.getConvertedOrderId(), row.getRemark(), cargoViews);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
