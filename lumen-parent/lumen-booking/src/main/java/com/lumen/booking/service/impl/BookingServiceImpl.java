package com.lumen.booking.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.booking.BookingErrorCode;
import com.lumen.booking.BookingException;
import com.lumen.booking.dto.BookingDtos;
import com.lumen.booking.dto.BookingGatewayDtos.BookingAck;
import com.lumen.booking.dto.BookingGatewayDtos.BookingRequest;
import com.lumen.booking.entity.Booking;
import com.lumen.booking.entity.BookingCargo;
import com.lumen.booking.event.BookingEvent;
import com.lumen.booking.mapper.BookingCargoMapper;
import com.lumen.booking.mapper.BookingMapper;
import com.lumen.booking.service.BookingChannelGateway;
import com.lumen.booking.service.BookingPreCheckHook;
import com.lumen.booking.service.BookingService;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.extension.state.StateMachineException;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.order.OrderConstants;
import com.lumen.order.dto.OrderDetailView;
import com.lumen.order.service.OrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** 订舱服务实现. 状态常量与 V48 的 BOOKING seed 逐字一致. */
@Slf4j
@Service
@RequiredArgsConstructor
public class BookingServiceImpl implements BookingService {

    public static final String SM_BOOKING = "BOOKING";
    public static final String PENDING = "PENDING";
    public static final String APPLYING = "APPLYING";
    public static final String BOOKED = "BOOKED";
    public static final String CONFIRMED = "CONFIRMED";
    public static final String ALLOCATED = "ALLOCATED";
    public static final String RETURNED = "RETURNED";
    public static final String AMENDED = "AMENDED";
    public static final String CANCELLED = "CANCELLED";

    private static final List<String> BOOKABLE_ORDER_STATES =
            List.of(OrderConstants.STATUS_CONFIRMED, OrderConstants.STATUS_IN_OPERATION);

    /** 4.58：订舱渠道枚举（对齐 06-订舱操作业务细化与 4.14 spec；空白缺省 EMAIL）. */
    private static final java.util.Set<String> ALLOWED_BOOKING_CHANNELS =
            java.util.Set.of("EDI", "API", "EMAIL", "PHONE", "WECHAT");
    private static final String DEFAULT_BOOKING_CHANNEL = "EMAIL";
    /** 与 t_booking.request_id VARCHAR(64) 对齐，避免超长插入变成 500. */
    private static final int REQUEST_ID_MAX_LEN = 64;

    private final BookingMapper bookingMapper;
    private final BookingCargoMapper cargoMapper;
    private final NumberGenerator numberGenerator;
    private final OrderService orderService;
    private final BookingPreCheckHook preCheckHook;
    private final BookingChannelGateway gateway;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;

    @Override
    public BookingDtos.View get(Long tenantId, Long bookingId) {
        Booking row = require(tenantId, bookingId);
        return toView(row, cargoOf(row));
    }

    @Override
    public List<BookingDtos.View> listForCustomer(Long tenantId, Long customerId, String status) {
        if (tenantId == null || customerId == null) {
            return List.of();
        }
        // 4.60：先经 OrderService 收集该客户全部委托单 id（每页 200，最多 50 页保护），
        // 再按 order_id IN (...) 查订舱 —— 避免跨模块直查 t_order。
        List<Long> orderIds = new ArrayList<>();
        for (int page = 1; page <= 50; page++) {
            com.lumen.common.api.PageResult<com.lumen.order.dto.OrderView> result =
                    orderService.pageByCustomer(customerId, page, 200, null, null);
            List<com.lumen.order.dto.OrderView> records =
                    result == null || result.getRecords() == null ? List.of() : result.getRecords();
            if (records.isEmpty()) {
                break;
            }
            for (com.lumen.order.dto.OrderView o : records) {
                orderIds.add(o.id());
            }
            if (records.size() < 200) {
                break;
            }
        }
        if (orderIds.isEmpty()) {
            return List.of();
        }
        LambdaQueryWrapper<Booking> q = new LambdaQueryWrapper<Booking>()
                .eq(Booking::getTenantId, tenantId)
                .in(Booking::getOrderId, orderIds);
        if (status != null && !status.isBlank()) {
            q.eq(Booking::getBookingStatus, status);
        }
        q.orderByDesc(Booking::getId);
        List<Booking> rows = bookingMapper.selectList(q);
        List<BookingDtos.View> views = new ArrayList<>(rows.size());
        for (Booking b : rows) {
            views.add(toView(b, cargoOf(b)));
        }
        return views;
    }

    @Override
    public BookingDtos.View getOwned(Long tenantId, Long bookingId, Long customerId) {
        Booking row = require(tenantId, bookingId);
        BookingDtos.View view = toView(row, cargoOf(row));
        OrderDetailView order = orderService.get(view.orderId());
        if (order == null || customerId == null || !customerId.equals(order.customerId())) {
            throw new BookingException(BookingErrorCode.CUSTOMER_MISMATCH, "订舱不属于当前客户");
        }
        return view;
    }

    @Override
    public List<BookingDtos.View> list(Long tenantId, String status, Long orderId) {
        if (tenantId == null) {
            throw new BookingException(BookingErrorCode.PARAM_INVALID, "缺少租户上下文");
        }
        LambdaQueryWrapper<Booking> q = new LambdaQueryWrapper<Booking>()
                .eq(Booking::getTenantId, tenantId);
        if (status != null && !status.isBlank()) {
            q.eq(Booking::getBookingStatus, status);
        }
        if (orderId != null) {
            q.eq(Booking::getOrderId, orderId);
        }
        q.orderByDesc(Booking::getId);
        return bookingMapper.selectList(q).stream()
                .map(row -> toView(row, cargoOf(row)))
                .toList();
    }

    @Override
    @Transactional
    public BookingDtos.View create(Long tenantId, BookingDtos.CreateRequest req) {
        if (tenantId == null || req == null || req.orderId() == null) {
            throw new BookingException(BookingErrorCode.PARAM_INVALID, "租户/委托单不能为空");
        }
        if (req.cargo() == null || req.cargo().isEmpty()) {
            throw new BookingException(BookingErrorCode.CARGO_INVALID, "订舱货物明细不能为空");
        }
        String bookingChannel = normalizeBookingChannel(req.bookingChannel());
        if (req.requestId() != null && req.requestId().length() > REQUEST_ID_MAX_LEN) {
            throw new BookingException(BookingErrorCode.PARAM_INVALID,
                    "请求幂等键长度不能超过 " + REQUEST_ID_MAX_LEN);
        }

        OrderDetailView order = orderService.get(req.orderId());
        if (order == null || !BOOKABLE_ORDER_STATES.contains(order.orderStatus())) {
            throw new BookingException(BookingErrorCode.ORDER_NOT_CONFIRMED);
        }

        List<BookingPreCheckHook.Cargo> checkCargo = new ArrayList<>();
        for (BookingDtos.CargoRequest c : req.cargo()) {
            checkCargo.add(new BookingPreCheckHook.Cargo(
                    c.containerNo(), c.containerTypeCode(), nz(c.qty()), nz(c.weightKg()),
                    nz(c.volumeCbm()), Boolean.TRUE.equals(c.isDangerous()), c.unNo(), c.dgrNo()));
        }
        List<String> warnings = preCheckHook.validate(new BookingPreCheckHook.BookingContext(
                tenantId, req.orderId(), req.carrierId(), req.etd(), checkCargo));
        warnings.forEach(w -> log.warn("订舱前置校验告警: {}", w));

        Booking row = new Booking();
        row.setTenantId(tenantId);
        row.setBookingNo(numberGenerator.generate("BK"));
        row.setOrderId(req.orderId());
        row.setCarrierId(req.carrierId());
        row.setVesselName(req.vesselName());
        row.setVoyageNo(req.voyageNo());
        row.setOriginPort(req.originPort());
        row.setDestPort(req.destPort());
        row.setEtd(req.etd());
        row.setEta(req.eta());
        row.setCutOffAt(req.cutOffAt());
        row.setVgmCutOffAt(req.vgmCutOffAt());
        row.setSiCutOffAt(req.siCutOffAt());
        row.setCustomsCutOffAt(req.customsCutOffAt());
        row.setDgrCutOffAt(req.dgrCutOffAt());
        row.setBookingStatus(PENDING);
        row.setBookingChannel(bookingChannel);
        row.setContractNo(req.contractNo());
        row.setRequestId(req.requestId() == null || req.requestId().isBlank()
                ? UUID.randomUUID().toString() : req.requestId());
        row.setGatewayAttempts(0);
        row.setRemark(req.remark());

        List<BookingCargo> cargoRows = new ArrayList<>();
        for (BookingDtos.CargoRequest c : req.cargo()) {
            BookingCargo cargo = new BookingCargo();
            cargo.setTenantId(tenantId);
            cargo.setContainerNo(c.containerNo());
            cargo.setSealNo(c.sealNo());
            cargo.setContainerTypeCode(c.containerTypeCode());
            cargo.setQty(nz(c.qty()));
            cargo.setWeightKg(nz(c.weightKg()));
            cargo.setVolumeCbm(nz(c.volumeCbm()));
            cargo.setMarks(c.marks());
            cargo.setCargoDesc(c.cargoDesc());
            cargo.setIsDangerous(Boolean.TRUE.equals(c.isDangerous()));
            cargo.setUnNo(c.unNo());
            cargo.setDgrNo(c.dgrNo());
            cargoRows.add(cargo);
        }

        try {
            bookingMapper.insert(row);
            for (BookingCargo cargo : cargoRows) {
                cargo.setBookingId(row.getId());
                cargoMapper.insert(cargo);
            }
        } catch (DuplicateKeyException e) {
            throw new BookingException(BookingErrorCode.REQUEST_ID_DUPLICATED);
        }

        return new BookingDtos.View(
                row.getId(), row.getBookingNo(), row.getOrderId(), row.getCarrierId(),
                row.getBookingStatus(), row.getBookingChannel(), row.getBookingConfirmNo(),
                row.getRequestId(), row.getEtd(), row.getEta(), row.getRemark(),
                row.getVesselName(), row.getVoyageNo(), row.getOriginPort(), row.getDestPort(),
                row.getCutOffAt(), row.getContractNo(), row.getAllocatedSpace(),
                cargoRows.stream().map(c -> new BookingDtos.CargoView(
                        c.getId(), c.getContainerNo(), c.getContainerTypeCode(), c.getQty(),
                        c.getWeightKg(), c.getVolumeCbm(), c.getCargoDesc(),
                        c.getIsDangerous(), c.getUnNo())).toList(),
                row.getVgmCutOffAt(), row.getSiCutOffAt(), row.getCustomsCutOffAt(),
                row.getDgrCutOffAt(), row.getGatewayAttempts(), row.getLastGatewayError());
    }

    @Override
    @Transactional
    public BookingDtos.View submit(Long tenantId, Long bookingId) {
        Booking row = require(tenantId, bookingId);
        if (APPLYING.equals(row.getBookingStatus()) && nzInt(row.getGatewayAttempts()) > 0) {
            return toView(row, cargoOf(row));
        }
        if (PENDING.equals(row.getBookingStatus())) {
            transition(row, PENDING, APPLYING, r -> {});
        } else if (!APPLYING.equals(row.getBookingStatus())) {
            throw new BookingException(BookingErrorCode.STATE_TRANSITION_INVALID);
        }

        BookingRequest request = new BookingRequest(row.getTenantId(), row.getId(), row.getOrderId(),
                row.getRequestId(), row.getBookingChannel(), row.getCarrierId(), row.getEtd(),
                cargoOf(row).size());
        BookingAck ack;
        try {
            ack = gateway.submit(request);
        } catch (BookingException e) {
            transition(row, APPLYING, PENDING, r -> r.setLastGatewayError(e.getMessage()));
            throw e;
        }
        if (ack == null || !ack.accepted()) {
            String error = ack == null ? "EMPTY_ACK" : ack.errorCode();
            transition(row, APPLYING, PENDING, r -> r.setLastGatewayError(error));
            throw new BookingException(BookingErrorCode.GATEWAY_REJECTED);
        }

        Booking update = new Booking();
        update.setGatewayAttempts(nzInt(row.getGatewayAttempts()) + 1);
        update.setBookingConfirmNo(ack.confirmNo());
        bookingMapper.update(update, new LambdaUpdateWrapper<Booking>()
                .eq(Booking::getTenantId, tenantId).eq(Booking::getId, bookingId)
                .eq(Booking::getBookingStatus, APPLYING));
        row.setGatewayAttempts(nzInt(row.getGatewayAttempts()) + 1);
        row.setBookingConfirmNo(ack.confirmNo());
        publish(row, BookingEvent.SUBMITTED, "外发订舱");
        return toView(row, cargoOf(row));
    }

    @Override
    @Transactional
    public BookingDtos.View acknowledge(Long tenantId, Long bookingId, String confirmNo) {
        if (confirmNo == null || confirmNo.isBlank()) {
            throw new BookingException(BookingErrorCode.PARAM_INVALID, "承运人确认号不能为空");
        }
        Booking row = require(tenantId, bookingId);
        transition(row, APPLYING, BOOKED, r -> r.setBookingConfirmNo(confirmNo));
        publish(row, BookingEvent.ACKNOWLEDGED, confirmNo);
        return toView(row, cargoOf(row));
    }

    @Override
    @Transactional
    public BookingDtos.View confirm(Long tenantId, Long bookingId) {
        Booking row = require(tenantId, bookingId);
        if (row.getBookingConfirmNo() == null || row.getBookingConfirmNo().isBlank()) {
            throw new BookingException(BookingErrorCode.PARAM_INVALID, "缺少承运人确认号");
        }
        transition(row, BOOKED, CONFIRMED, r -> {});
        publish(row, BookingEvent.CONFIRMED, row.getBookingConfirmNo());
        return toView(row, cargoOf(row));
    }

    @Override
    @Transactional
    public BookingDtos.View allocate(Long tenantId, Long bookingId, String allocatedSpace) {
        Booking row = require(tenantId, bookingId);
        transition(row, CONFIRMED, ALLOCATED, r -> r.setAllocatedSpace(allocatedSpace));
        publish(row, BookingEvent.ALLOCATED, allocatedSpace);
        return toView(row, cargoOf(row));
    }

    @Override
    @Transactional
    public BookingDtos.View returned(Long tenantId, Long bookingId, String reason) {
        Booking row = require(tenantId, bookingId);
        transition(row, row.getBookingStatus(), RETURNED, r -> {});
        publish(row, BookingEvent.RETURNED, reason);
        return toView(row, cargoOf(row));
    }

    @Override
    @Transactional
    public BookingDtos.View amend(Long tenantId, Long bookingId, String reason) {
        Booking row = require(tenantId, bookingId);
        transition(row, row.getBookingStatus(), AMENDED, r -> {});
        publish(row, BookingEvent.AMENDED, reason);
        return toView(row, cargoOf(row));
    }

    @Override
    @Transactional
    public BookingDtos.View cancel(Long tenantId, Long bookingId, String reason) {
        Booking row = require(tenantId, bookingId);
        transition(row, row.getBookingStatus(), CANCELLED, r -> {});
        publish(row, BookingEvent.CANCELLED, reason);
        return toView(row, cargoOf(row));
    }

    private Booking require(Long tenantId, Long bookingId) {
        Booking row = bookingMapper.selectOne(new LambdaQueryWrapper<Booking>()
                .eq(Booking::getTenantId, tenantId).eq(Booking::getId, bookingId));
        if (row == null) {
            throw new BookingException(BookingErrorCode.NOT_FOUND, "订舱单不存在");
        }
        return row;
    }

    /** 合法性以 V48 的 BOOKING 状态机为准；写库用状态 CAS，0 行 ⇒ 409. */
    private void transition(Booking row, String from, String to, Consumer<Booking> mutator) {
        try {
            stateMachineEngine.assertTransition(SM_BOOKING, from, to);
        } catch (StateMachineException e) {
            throw new BookingException(BookingErrorCode.STATE_TRANSITION_INVALID);
        }
        Booking update = new Booking();
        update.setBookingStatus(to);
        mutator.accept(update);
        int affected = bookingMapper.update(update, new LambdaUpdateWrapper<Booking>()
                .eq(Booking::getTenantId, row.getTenantId())
                .eq(Booking::getId, row.getId())
                .eq(Booking::getBookingStatus, from));
        if (affected == 0) {
            throw new BookingException(BookingErrorCode.STATE_TRANSITION_INVALID);
        }
        row.setBookingStatus(to);
        mutator.accept(row);
    }

    private void publish(Booking row, String eventType, String reason) {
        eventBus.publish(BookingEvent.of(eventType, row.getTenantId(), row.getId(),
                row.getOrderId(), reason));
    }

    private List<BookingCargo> cargoOf(Booking row) {
        return cargoMapper.selectList(new LambdaQueryWrapper<BookingCargo>()
                .eq(BookingCargo::getTenantId, row.getTenantId())
                .eq(BookingCargo::getBookingId, row.getId()));
    }

    private static BookingDtos.View toView(Booking row, List<BookingCargo> cargo) {
        return new BookingDtos.View(row.getId(), row.getBookingNo(), row.getOrderId(),
                row.getCarrierId(), row.getBookingStatus(), row.getBookingChannel(),
                row.getBookingConfirmNo(), row.getRequestId(), row.getEtd(), row.getEta(),
                row.getRemark(), row.getVesselName(), row.getVoyageNo(),
                row.getOriginPort(), row.getDestPort(), row.getCutOffAt(),
                row.getContractNo(), row.getAllocatedSpace(),
                cargo.stream().map(c -> new BookingDtos.CargoView(
                        c.getId(), c.getContainerNo(), c.getContainerTypeCode(), c.getQty(),
                        c.getWeightKg(), c.getVolumeCbm(), c.getCargoDesc(),
                        c.getIsDangerous(), c.getUnNo())).toList(),
                row.getVgmCutOffAt(), row.getSiCutOffAt(), row.getCustomsCutOffAt(),
                row.getDgrCutOffAt(), row.getGatewayAttempts(), row.getLastGatewayError());
    }

    /** 4.58：渠道空白缺省 EMAIL，其余必须是五大枚举之一，否则 400 PARAM_INVALID. */
    private static String normalizeBookingChannel(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_BOOKING_CHANNEL;
        }
        String channel = raw.trim();
        if (!ALLOWED_BOOKING_CHANNELS.contains(channel)) {
            throw new BookingException(BookingErrorCode.PARAM_INVALID, "不支持的订舱渠道: " + channel);
        }
        return channel;
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static int nzInt(Integer v) {
        return v == null ? 0 : v;
    }
}
