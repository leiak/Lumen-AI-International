package com.lumen.booking.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.booking.BookingErrorCode;
import com.lumen.booking.BookingException;
import com.lumen.booking.dto.SiDtos;
import com.lumen.booking.entity.Booking;
import com.lumen.booking.entity.ShippingInstruction;
import com.lumen.booking.event.BookingEvent;
import com.lumen.booking.mapper.BookingMapper;
import com.lumen.booking.mapper.ShippingInstructionMapper;
import com.lumen.booking.service.SiService;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.extension.state.StateMachineException;
import com.lumen.numbering.service.NumberGenerator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.function.Consumer;

/** 补料服务实现. 状态常量与 V48 的 SI seed 逐字一致. */
@Service
@RequiredArgsConstructor
public class SiServiceImpl implements SiService {

    public static final String SM_SI = "SI";
    public static final String DRAFT = "DRAFT";
    public static final String SUBMITTED = "SUBMITTED";
    public static final String CONFIRMED = "CONFIRMED";
    public static final String REJECTED = "REJECTED";
    public static final String COMPLETED = "COMPLETED";

    private final ShippingInstructionMapper siMapper;
    private final BookingMapper bookingMapper;
    private final NumberGenerator numberGenerator;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;

    @Override
    public SiDtos.View get(Long tenantId, Long siId) {
        return toView(require(tenantId, siId));
    }

    @Override
    public java.util.List<SiDtos.View> listByBooking(Long tenantId, Long bookingId) {
        return siMapper.selectList(new LambdaQueryWrapper<ShippingInstruction>()
                        .eq(ShippingInstruction::getTenantId, tenantId)
                        .eq(ShippingInstruction::getBookingId, bookingId)
                        .orderByDesc(ShippingInstruction::getId))
                .stream().map(SiServiceImpl::toView).toList();
    }

    @Override
    @Transactional
    public SiDtos.View createDraft(Long tenantId, SiDtos.CreateRequest req) {
        if (tenantId == null || req == null || req.bookingId() == null) {
            throw new BookingException(BookingErrorCode.PARAM_INVALID);
        }
        Booking booking = bookingMapper.selectOne(new LambdaQueryWrapper<Booking>()
                .eq(Booking::getTenantId, tenantId).eq(Booking::getId, req.bookingId()));
        if (booking == null) {
            throw new BookingException(BookingErrorCode.NOT_FOUND, "订舱单不存在");
        }
        ShippingInstruction si = new ShippingInstruction();
        si.setTenantId(tenantId);
        si.setSiNo(numberGenerator.generate("SI"));
        si.setBookingId(booking.getId());
        si.setSiStatus(DRAFT);
        si.setVgmWeightKg(req.vgmWeightKg());
        si.setVgmMethod(req.vgmMethod());
        si.setVgmCertNo(req.vgmCertNo());
        si.setAmsNo(req.amsNo());
        si.setEnsNo(req.ensNo());
        si.setAfrNo(req.afrNo());
        si.setIsrNo(req.isrNo());
        si.setIsDangerous(Boolean.TRUE.equals(req.isDangerous()));
        siMapper.insert(si);
        return toView(si);
    }

    @Override
    @Transactional
    public SiDtos.View submit(Long tenantId, Long siId) {
        ShippingInstruction si = require(tenantId, siId);
        if (si.getVgmMethod() == null || si.getVgmMethod().isBlank()) {
            throw new BookingException(BookingErrorCode.PARAM_INVALID, "VGM 计量方法必填");
        }
        transition(si, DRAFT, SUBMITTED, r -> r.setSubmitAt(LocalDateTime.now()));
        publish(si, BookingEvent.SI_SUBMITTED, "提交补料");
        return toView(si);
    }

    @Override
    @Transactional
    public SiDtos.View confirm(Long tenantId, Long siId) {
        ShippingInstruction si = require(tenantId, siId);
        if (si.getVgmCertNo() == null || si.getVgmCertNo().isBlank()
                || si.getVgmWeightKg() == null
                || si.getVgmWeightKg().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BookingException(BookingErrorCode.VGM_REQUIRED);
        }
        transition(si, SUBMITTED, CONFIRMED, r -> r.setConfirmAt(LocalDateTime.now()));
        publish(si, BookingEvent.SI_CONFIRMED, si.getVgmCertNo());
        return toView(si);
    }

    @Override
    @Transactional
    public SiDtos.View reject(Long tenantId, Long siId, String reason) {
        ShippingInstruction si = require(tenantId, siId);
        transition(si, SUBMITTED, REJECTED, r -> r.setRejectReason(reason));
        publish(si, BookingEvent.SI_REJECTED, reason);
        return toView(si);
    }

    @Override
    @Transactional
    public SiDtos.View complete(Long tenantId, Long siId) {
        ShippingInstruction si = require(tenantId, siId);
        transition(si, CONFIRMED, COMPLETED, r -> r.setSiCompletedAt(LocalDateTime.now()));
        publish(si, BookingEvent.SI_COMPLETED, "归档");
        return toView(si);
    }

    private ShippingInstruction require(Long tenantId, Long siId) {
        ShippingInstruction si = siMapper.selectOne(new LambdaQueryWrapper<ShippingInstruction>()
                .eq(ShippingInstruction::getTenantId, tenantId).eq(ShippingInstruction::getId, siId));
        if (si == null) {
            throw new BookingException(BookingErrorCode.NOT_FOUND, "补料单不存在");
        }
        return si;
    }

    private void transition(ShippingInstruction si, String from, String to,
                            Consumer<ShippingInstruction> mutator) {
        try {
            stateMachineEngine.assertTransition(SM_SI, from, to);
        } catch (StateMachineException e) {
            throw new BookingException(BookingErrorCode.STATE_TRANSITION_INVALID);
        }
        ShippingInstruction update = new ShippingInstruction();
        update.setSiStatus(to);
        mutator.accept(update);
        int affected = siMapper.update(update, new LambdaUpdateWrapper<ShippingInstruction>()
                .eq(ShippingInstruction::getTenantId, si.getTenantId())
                .eq(ShippingInstruction::getId, si.getId())
                .eq(ShippingInstruction::getSiStatus, from));
        if (affected == 0) {
            throw new BookingException(BookingErrorCode.STATE_TRANSITION_INVALID);
        }
        si.setSiStatus(to);
        mutator.accept(si);
    }

    private void publish(ShippingInstruction si, String eventType, String reason) {
        Booking booking = bookingMapper.selectOne(new LambdaQueryWrapper<Booking>()
                .eq(Booking::getTenantId, si.getTenantId()).eq(Booking::getId, si.getBookingId()));
        eventBus.publish(BookingEvent.of(eventType, si.getTenantId(), si.getBookingId(),
                booking == null ? null : booking.getOrderId(), reason));
    }

    private static SiDtos.View toView(ShippingInstruction si) {
        return new SiDtos.View(si.getId(), si.getSiNo(), si.getBookingId(), si.getSiStatus(),
                si.getVgmCertNo(), si.getRejectReason(), si.getIsDangerous(),
                si.getVgmWeightKg(), si.getVgmMethod(), si.getAmsNo(), si.getEnsNo(),
                si.getAfrNo(), si.getIsrNo(), si.getSubmitAt(), si.getConfirmAt(),
                si.getSiCompletedAt());
    }
}
