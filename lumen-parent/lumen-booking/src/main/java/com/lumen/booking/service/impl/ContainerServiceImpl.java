package com.lumen.booking.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.booking.BookingErrorCode;
import com.lumen.booking.BookingException;
import com.lumen.booking.dto.ContainerDtos;
import com.lumen.booking.entity.BillOfLading;
import com.lumen.booking.entity.Booking;
import com.lumen.booking.entity.Container;
import com.lumen.booking.event.BookingEvent;
import com.lumen.booking.mapper.BillOfLadingMapper;
import com.lumen.booking.mapper.BookingMapper;
import com.lumen.booking.mapper.ContainerMapper;
import com.lumen.booking.service.ContainerService;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.extension.state.StateMachineException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.function.Consumer;

/** 集装箱节点服务实现. 状态常量与 V48 的 CONTAINER seed 逐字一致. */
@Service
@RequiredArgsConstructor
public class ContainerServiceImpl implements ContainerService {

    public static final String SM_CONTAINER = "CONTAINER";
    public static final String PRE_PICKUP = "PRE_PICKUP";
    public static final String PICKED = "PICKED";
    public static final String STUFFED = "STUFFED";
    public static final String GATED_IN = "GATED_IN";
    public static final String LOADED = "LOADED";
    public static final String IN_TRANSIT = "IN_TRANSIT";
    public static final String DISCHARGED = "DISCHARGED";
    public static final String DELIVERED_OUT = "DELIVERED_OUT";
    public static final String DISPATCHED = "DISPATCHED";
    public static final String SIGNED = "SIGNED";
    public static final String EXCEPTION = "EXCEPTION";

    private final ContainerMapper containerMapper;
    private final BookingMapper bookingMapper;
    private final BillOfLadingMapper blMapper;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;

    @Override
    public ContainerDtos.View get(Long tenantId, Long containerId) {
        return toView(require(tenantId, containerId));
    }

    @Override
    public java.util.List<ContainerDtos.View> listByBooking(Long tenantId, Long bookingId) {
        return containerMapper.selectList(new LambdaQueryWrapper<Container>()
                        .eq(Container::getTenantId, tenantId)
                        .eq(Container::getBookingId, bookingId)
                        .orderByDesc(Container::getId))
                .stream().map(ContainerServiceImpl::toView).toList();
    }

    @Override
    @Transactional
    public ContainerDtos.View create(Long tenantId, ContainerDtos.CreateRequest req) {
        if (tenantId == null || req == null || req.bookingId() == null
                || req.containerNo() == null || req.containerNo().isBlank()) {
            throw new BookingException(BookingErrorCode.PARAM_INVALID);
        }
        Container row = new Container();
        row.setTenantId(tenantId);
        row.setBookingId(req.bookingId());
        row.setContainerNo(req.containerNo());
        row.setBlId(req.blId());
        row.setContainerTypeCode(req.containerTypeCode());
        row.setSealNo(req.sealNo());
        row.setSealStatus("INTACT");
        row.setCarrierId(req.carrierId());
        row.setVesselName(req.vesselName());
        row.setVoyageNo(req.voyageNo());
        row.setEtd(req.etd());
        row.setEta(req.eta());
        row.setCurrentStatus(PRE_PICKUP);
        try {
            containerMapper.insert(row);
        } catch (DuplicateKeyException e) {
            throw new BookingException(BookingErrorCode.STATE_TRANSITION_INVALID,
                    "柜号已存在: " + req.containerNo());
        }
        return toView(row);
    }

    @Override
    @Transactional
    public ContainerDtos.View transition(Long tenantId, Long containerId, String action, String reason) {
        Container row = require(tenantId, containerId);
        Step step = stepOf(action, row.getCurrentStatus());
        if ("gate_in".equals(action)) {
            requireBlConfirmed(row);
        }
        transition(row, step.from(), step.to(), step.mutator());
        publish(row, step.event(), reason);
        if ("load".equals(action)) {
            publish(row, BookingEvent.MILESTONE_REACHED, "CONTAINER_LOADED");
        }
        if ("sign".equals(action)) {
            publish(row, BookingEvent.MILESTONE_REACHED, "CONTAINER_SIGNED");
        }
        return toView(row);
    }

    private Step stepOf(String action, String current) {
        return switch (action == null ? "" : action) {
            case "pick" -> new Step(PRE_PICKUP, PICKED, BookingEvent.CONTAINER_PICKED,
                    r -> {});
            case "stuff" -> new Step(PICKED, STUFFED, BookingEvent.CONTAINER_STUFFED,
                    r -> {});
            case "gate_in" -> new Step(STUFFED, GATED_IN, BookingEvent.CONTAINER_GATED_IN,
                    r -> r.setGateInAt(LocalDateTime.now()));
            case "load" -> new Step(GATED_IN, LOADED, BookingEvent.CONTAINER_LOADED,
                    r -> r.setLoadedAt(LocalDateTime.now()));
            case "depart" -> new Step(LOADED, IN_TRANSIT, BookingEvent.CONTAINER_DEPARTED,
                    r -> r.setGateOutAt(LocalDateTime.now()));
            case "discharge" -> new Step(IN_TRANSIT, DISCHARGED, BookingEvent.CONTAINER_ARRIVED,
                    r -> r.setDischargedAt(LocalDateTime.now()));
            case "deliver_out" -> new Step(DISCHARGED, DELIVERED_OUT,
                    BookingEvent.CONTAINER_DELIVERED_OUT, r -> {});
            case "dispatch" -> new Step(DELIVERED_OUT, DISPATCHED,
                    BookingEvent.CONTAINER_DELIVERED, r -> {});
            case "sign" -> new Step(DISPATCHED, SIGNED, BookingEvent.CONTAINER_DELIVERED,
                    r -> {});
            case "exception" -> new Step(current, EXCEPTION, BookingEvent.CONTAINER_EXCEPTION,
                    r -> {});
            default -> throw new BookingException(BookingErrorCode.PARAM_INVALID,
                    "未知集装箱动作: " + action);
        };
    }

    private void requireBlConfirmed(Container row) {
        if (row.getBlId() == null) {
            throw new BookingException(BookingErrorCode.SI_NOT_CONFIRMED, "进港前需关联提单");
        }
        BillOfLading bl = blMapper.selectOne(new LambdaQueryWrapper<BillOfLading>()
                .eq(BillOfLading::getTenantId, row.getTenantId())
                .eq(BillOfLading::getId, row.getBlId()));
        if (bl == null || !"CONFIRMED".equals(bl.getBlStatus())) {
            throw new BookingException(BookingErrorCode.SI_NOT_CONFIRMED, "提单未确认，不能进港");
        }
    }

    private Container require(Long tenantId, Long containerId) {
        Container row = containerMapper.selectOne(new LambdaQueryWrapper<Container>()
                .eq(Container::getTenantId, tenantId).eq(Container::getId, containerId));
        if (row == null) {
            throw new BookingException(BookingErrorCode.NOT_FOUND, "集装箱不存在");
        }
        return row;
    }

    private void transition(Container row, String from, String to,
                            Consumer<Container> mutator) {
        try {
            stateMachineEngine.assertTransition(SM_CONTAINER, from, to);
        } catch (StateMachineException e) {
            throw new BookingException(BookingErrorCode.STATE_TRANSITION_INVALID);
        }
        Container update = new Container();
        update.setCurrentStatus(to);
        mutator.accept(update);
        int affected = containerMapper.update(update, new LambdaUpdateWrapper<Container>()
                .eq(Container::getTenantId, row.getTenantId())
                .eq(Container::getId, row.getId())
                .eq(Container::getCurrentStatus, from));
        if (affected == 0) {
            throw new BookingException(BookingErrorCode.STATE_TRANSITION_INVALID);
        }
        row.setCurrentStatus(to);
        mutator.accept(row);
    }

    private void publish(Container row, String eventType, String reason) {
        Booking booking = bookingMapper.selectOne(new LambdaQueryWrapper<Booking>()
                .eq(Booking::getTenantId, row.getTenantId()).eq(Booking::getId, row.getBookingId()));
        eventBus.publish(BookingEvent.of(eventType, row.getTenantId(), row.getBookingId(),
                booking == null ? null : booking.getOrderId(), reason));
    }

    private static ContainerDtos.View toView(Container row) {
        return new ContainerDtos.View(row.getId(), row.getContainerNo(), row.getBookingId(),
                row.getBlId(), row.getCurrentStatus(), row.getSealNo(),
                row.getContainerTypeCode(), row.getCarrierId(), row.getVesselName(),
                row.getVoyageNo(), row.getEtd(), row.getEta(), row.getGateInAt(),
                row.getLoadedAt(), row.getDischargedAt());
    }

    private record Step(String from, String to, String event, Consumer<Container> mutator) {}
}
