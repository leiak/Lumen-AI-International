package com.lumen.booking.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.booking.BookingErrorCode;
import com.lumen.booking.BookingException;
import com.lumen.booking.dto.BlDtos;
import com.lumen.booking.entity.BillOfLading;
import com.lumen.booking.entity.BlCargo;
import com.lumen.booking.entity.Booking;
import com.lumen.booking.entity.ShippingInstruction;
import com.lumen.booking.event.BookingEvent;
import com.lumen.booking.mapper.BillOfLadingMapper;
import com.lumen.booking.mapper.BlCargoMapper;
import com.lumen.booking.mapper.BookingMapper;
import com.lumen.booking.mapper.ShippingInstructionMapper;
import com.lumen.booking.service.BlService;
import com.lumen.booking.service.DocumentHook;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.extension.state.StateMachineException;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.order.dto.OrderDetailView;
import com.lumen.order.service.OrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** 提单服务实现. 状态常量与 V48 的 BL seed 逐字一致. */
@Service
@RequiredArgsConstructor
public class BlServiceImpl implements BlService {

    public static final String SM_BL = "BL";
    public static final String DRAFT = "DRAFT";
    public static final String PENDING_CONFIRM = "PENDING_CONFIRM";
    public static final String CONFIRMED = "CONFIRMED";
    public static final String ISSUED = "ISSUED";
    public static final String RELEASED = "RELEASED";
    public static final String TELEX_RELEASE = "TELEX_RELEASE";
    public static final String AMENDED = "AMENDED";
    public static final String VOIDED = "VOIDED";

    private final BillOfLadingMapper blMapper;
    private final BlCargoMapper blCargoMapper;
    private final BookingMapper bookingMapper;
    private final ShippingInstructionMapper siMapper;
    private final NumberGenerator numberGenerator;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;
    private final DocumentHook documentHook;
    private final OrderService orderService;

    @Override
    public BlDtos.View get(Long tenantId, Long blId) {
        BillOfLading bl = require(tenantId, blId);
        return toView(bl, cargoOf(bl));
    }

    @Override
    public List<BlDtos.View> listByBooking(Long tenantId, Long bookingId) {
        List<BillOfLading> rows = blMapper.selectList(new LambdaQueryWrapper<BillOfLading>()
                .eq(BillOfLading::getTenantId, tenantId)
                .eq(BillOfLading::getBookingId, bookingId)
                .orderByDesc(BillOfLading::getId));
        List<BlDtos.View> views = new ArrayList<>(rows.size());
        for (BillOfLading bl : rows) {
            views.add(toView(bl, cargoOf(bl)));
        }
        return views;
    }

    @Override
    public BlDtos.View getOwned(Long tenantId, Long blId, Long customerId) {
        BillOfLading bl = require(tenantId, blId);
        BlDtos.View view = toView(bl, cargoOf(bl));
        OrderDetailView order = orderService.get(view.orderId());
        if (order == null || customerId == null
                || !customerId.equals(order.customerId())) {
            throw new BookingException(BookingErrorCode.CUSTOMER_MISMATCH);
        }
        return view;
    }

    @Override
    @Transactional
    public BlDtos.View createDraft(Long tenantId, BlDtos.CreateRequest req) {
        if (tenantId == null || req == null || req.bookingId() == null) {
            throw new BookingException(BookingErrorCode.PARAM_INVALID);
        }
        Booking booking = bookingMapper.selectOne(new LambdaQueryWrapper<Booking>()
                .eq(Booking::getTenantId, tenantId).eq(Booking::getId, req.bookingId()));
        if (booking == null) {
            throw new BookingException(BookingErrorCode.NOT_FOUND, "订舱单不存在");
        }
        if (!List.of("BOOKED", "CONFIRMED", "ALLOCATED").contains(booking.getBookingStatus())) {
            throw new BookingException(BookingErrorCode.STATE_TRANSITION_INVALID, "订舱状态不允许编制提单");
        }

        BillOfLading bl = new BillOfLading();
        bl.setTenantId(tenantId);
        bl.setBlNo(numberGenerator.generate("BL"));
        bl.setBookingId(booking.getId());
        bl.setOrderId(booking.getOrderId());
        bl.setBlType(req.blType() == null ? "ORIGINAL" : req.blType());
        bl.setShipperId(req.shipperId());
        bl.setConsigneeId(req.consigneeId());
        bl.setNotifyPartyId(req.notifyPartyId());
        bl.setBlStatus(DRAFT);
        bl.setReleaseType(req.releaseType());
        bl.setFreightTerm(req.freightTerm());
        bl.setIsOriginalCount(req.originalCopies() == null ? 0 : req.originalCopies());
        bl.setMarksAndNos(req.marksAndNos());
        bl.setCargoDesc(req.cargoDesc());
        bl.setTotalPkgs(nz(req.totalPkgs()));
        bl.setTotalWeight(nz(req.totalWeight()));
        bl.setTotalVolume(nz(req.totalVolume()));
        bl.setBlAmendFeeAmount(BigDecimal.ZERO);
        bl.setSettlementConfirmed(false);

        List<BlCargo> cargoRows = new ArrayList<>();
        if (req.cargo() != null) {
            for (BlDtos.CargoRequest c : req.cargo()) {
                BlCargo cargo = new BlCargo();
                cargo.setTenantId(tenantId);
                cargo.setMarks(c.marks());
                cargo.setCargoDesc(c.cargoDesc());
                cargo.setPkgs(nz(c.pkgs()));
                cargo.setPkgType(c.pkgType());
                cargo.setWeightKg(nz(c.weightKg()));
                cargo.setVolumeCbm(nz(c.volumeCbm()));
                cargo.setHsCode(c.hsCode());
                cargo.setCargoValue(c.cargoValue());
                cargo.setCurrencyCode(c.currencyCode());
                cargoRows.add(cargo);
            }
        }
        blMapper.insert(bl);
        for (BlCargo cargo : cargoRows) {
            cargo.setBlId(bl.getId());
            blCargoMapper.insert(cargo);
        }
        return toView(bl, cargoRows);
    }

    @Override
    @Transactional
    public BlDtos.View submit(Long tenantId, Long blId) {
        BillOfLading bl = require(tenantId, blId);
        Booking booking = bookingMapper.selectOne(new LambdaQueryWrapper<Booking>()
                .eq(Booking::getTenantId, tenantId).eq(Booking::getId, bl.getBookingId()));
        if (booking == null) {
            throw new BookingException(BookingErrorCode.NOT_FOUND, "订舱单不存在");
        }
        Long confirmedSi = siMapper.selectCount(new LambdaQueryWrapper<ShippingInstruction>()
                .eq(ShippingInstruction::getTenantId, tenantId)
                .eq(ShippingInstruction::getBookingId, booking.getId())
                .eq(ShippingInstruction::getSiStatus, "CONFIRMED"));
        if (confirmedSi == null || confirmedSi == 0L) {
            throw new BookingException(BookingErrorCode.SI_NOT_CONFIRMED);
        }
        transition(bl, DRAFT, PENDING_CONFIRM, r -> {});
        publish(bl, BookingEvent.BL_PENDING_CONFIRM, "提交客户复核");
        return toView(bl, cargoOf(bl));
    }

    @Override
    @Transactional
    public BlDtos.View confirm(Long tenantId, Long blId) {
        BillOfLading bl = require(tenantId, blId);
        transition(bl, PENDING_CONFIRM, CONFIRMED, r -> {});
        publish(bl, BookingEvent.BL_CONFIRMED, "客户确认");
        return toView(bl, cargoOf(bl));
    }

    @Override
    @Transactional
    public BlDtos.View returnToDraft(Long tenantId, Long blId, String reason) {
        BillOfLading bl = require(tenantId, blId);
        transition(bl, PENDING_CONFIRM, DRAFT, r -> r.setAmendReason(reason));
        publish(bl, BookingEvent.BL_RETURNED, reason);
        return toView(bl, cargoOf(bl));
    }

    @Override
    @Transactional
    public BlDtos.View amend(Long tenantId, Long blId, String reason, BigDecimal fee) {
        BillOfLading bl = require(tenantId, blId);
        transition(bl, CONFIRMED, AMENDED, r -> {
            r.setAmendReason(reason);
            r.setBlAmendFeeAmount(nz(fee));
        });
        publish(bl, BookingEvent.BL_AMENDED, reason);
        return toView(bl, cargoOf(bl));
    }

    @Override
    @Transactional
    public BlDtos.View issue(Long tenantId, Long blId, LocalDate issueDate) {
        if (issueDate == null) {
            throw new BookingException(BookingErrorCode.PARAM_INVALID, "签发日期不能为空");
        }
        BillOfLading bl = require(tenantId, blId);
        transition(bl, CONFIRMED, ISSUED, r -> r.setIssueDate(issueDate));
        publish(bl, BookingEvent.BL_ISSUED, issueDate.toString());
        return toView(bl, cargoOf(bl));
    }

    @Override
    @Transactional
    public BlDtos.View release(Long tenantId, Long blId, String releasedTo) {
        BillOfLading bl = require(tenantId, blId);
        requireClearance(bl);
        transition(bl, ISSUED, RELEASED, r -> {
            r.setReleasedAt(LocalDateTime.now());
            r.setReleasedTo(releasedTo);
        });
        publish(bl, BookingEvent.BL_RELEASED, releasedTo);
        return toView(bl, cargoOf(bl));
    }

    @Override
    @Transactional
    public BlDtos.View telexRelease(Long tenantId, Long blId, Long authorizedBy) {
        BillOfLading bl = require(tenantId, blId);
        requireClearance(bl);
        transition(bl, ISSUED, TELEX_RELEASE, r -> {
            r.setTelexReleaseAt(LocalDateTime.now());
            r.setReleaseAuthorizedBy(authorizedBy);
        });
        publish(bl, BookingEvent.BL_TELEX_RELEASE, String.valueOf(authorizedBy));
        return toView(bl, cargoOf(bl));
    }

    @Override
    @Transactional
    public BlDtos.View voidBl(Long tenantId, Long blId, String reason) {
        BillOfLading bl = require(tenantId, blId);
        transition(bl, bl.getBlStatus(), VOIDED, r -> r.setAmendReason(reason));
        publish(bl, BookingEvent.BL_VOIDED, reason);
        return toView(bl, cargoOf(bl));
    }

    @Override
    public byte[] render(Long tenantId, String documentType, Long documentId) {
        return documentHook.render(new DocumentHook.DocumentRequest(tenantId, documentType, documentId));
    }

    private void requireClearance(BillOfLading bl) {
        boolean cleared = Boolean.TRUE.equals(bl.getSettlementConfirmed())
                || bl.getReleaseAuthorizedBy() != null;
        if (!cleared || bl.getReleaseType() == null
                || !List.of("ORIGINAL", "TELEX", "SWB").contains(bl.getReleaseType())) {
            throw new BookingException(BookingErrorCode.BL_RELEASE_NOT_CLEARED);
        }
    }

    private BillOfLading require(Long tenantId, Long blId) {
        BillOfLading bl = blMapper.selectOne(new LambdaQueryWrapper<BillOfLading>()
                .eq(BillOfLading::getTenantId, tenantId).eq(BillOfLading::getId, blId));
        if (bl == null) {
            throw new BookingException(BookingErrorCode.NOT_FOUND, "提单不存在");
        }
        return bl;
    }

    private void transition(BillOfLading bl, String from, String to, Consumer<BillOfLading> mutator) {
        try {
            stateMachineEngine.assertTransition(SM_BL, from, to);
        } catch (StateMachineException e) {
            throw new BookingException(BookingErrorCode.STATE_TRANSITION_INVALID);
        }
        BillOfLading update = new BillOfLading();
        update.setBlStatus(to);
        mutator.accept(update);
        int affected = blMapper.update(update, new LambdaUpdateWrapper<BillOfLading>()
                .eq(BillOfLading::getTenantId, bl.getTenantId())
                .eq(BillOfLading::getId, bl.getId())
                .eq(BillOfLading::getBlStatus, from));
        if (affected == 0) {
            throw new BookingException(BookingErrorCode.STATE_TRANSITION_INVALID);
        }
        bl.setBlStatus(to);
        mutator.accept(bl);
    }

    private void publish(BillOfLading bl, String eventType, String reason) {
        eventBus.publish(BookingEvent.of(eventType, bl.getTenantId(), bl.getBookingId(),
                bl.getOrderId(), reason));
    }

    private List<BlCargo> cargoOf(BillOfLading bl) {
        return blCargoMapper.selectList(new LambdaQueryWrapper<BlCargo>()
                .eq(BlCargo::getTenantId, bl.getTenantId()).eq(BlCargo::getBlId, bl.getId()));
    }

    private static BlDtos.View toView(BillOfLading bl, List<BlCargo> cargo) {
        return new BlDtos.View(bl.getId(), bl.getBlNo(), bl.getBookingId(), bl.getOrderId(),
                bl.getBlStatus(), bl.getReleaseType(), bl.getIssueDate(),
                bl.getSettlementConfirmed(), bl.getAmendReason(),
                cargo.stream().map(c -> new BlDtos.CargoView(c.getId(), c.getMarks(),
                        c.getCargoDesc(), c.getPkgs(), c.getHsCode(),
                        c.getPkgType(), c.getWeightKg(), c.getVolumeCbm(),
                        c.getCargoValue(), c.getCurrencyCode())).toList(),
                bl.getBlType(), bl.getFreightTerm(), bl.getIsOriginalCount(),
                bl.getTotalPkgs(), bl.getTotalWeight(), bl.getTotalVolume(),
                bl.getMarksAndNos(), bl.getCargoDesc(), bl.getBlAmendFeeAmount(),
                bl.getReleasedTo());
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
