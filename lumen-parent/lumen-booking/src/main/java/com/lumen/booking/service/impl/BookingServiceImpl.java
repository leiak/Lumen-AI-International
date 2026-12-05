package com.lumen.booking.service.impl;

import com.lumen.booking.BookingErrorCode;
import com.lumen.booking.BookingException;
import com.lumen.booking.dto.BookingDtos;
import com.lumen.booking.entity.Booking;
import com.lumen.booking.entity.BookingCargo;
import com.lumen.booking.mapper.BookingCargoMapper;
import com.lumen.booking.mapper.BookingMapper;
import com.lumen.booking.service.BookingPreCheckHook;
import com.lumen.booking.service.BookingService;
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

/** 订舱服务实现. 状态常量与 V48 的 BOOKING seed 逐字一致. */
@Slf4j
@Service
@RequiredArgsConstructor
public class BookingServiceImpl implements BookingService {

    public static final String PENDING = "PENDING";

    private static final List<String> BOOKABLE_ORDER_STATES =
            List.of(OrderConstants.STATUS_CONFIRMED, OrderConstants.STATUS_IN_OPERATION);

    private final BookingMapper bookingMapper;
    private final BookingCargoMapper cargoMapper;
    private final NumberGenerator numberGenerator;
    private final OrderService orderService;
    private final BookingPreCheckHook preCheckHook;

    @Override
    @Transactional
    public BookingDtos.View create(Long tenantId, BookingDtos.CreateRequest req) {
        if (tenantId == null || req == null || req.orderId() == null) {
            throw new BookingException(BookingErrorCode.PARAM_INVALID, "租户/委托单不能为空");
        }
        if (req.cargo() == null || req.cargo().isEmpty()) {
            throw new BookingException(BookingErrorCode.CARGO_INVALID, "订舱货物明细不能为空");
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
        row.setBookingChannel(req.bookingChannel() == null ? "EMAIL" : req.bookingChannel());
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
                cargoRows.stream().map(c -> new BookingDtos.CargoView(
                        c.getId(), c.getContainerNo(), c.getContainerTypeCode(), c.getQty(),
                        c.getWeightKg(), c.getVolumeCbm(), c.getCargoDesc(),
                        c.getIsDangerous(), c.getUnNo())).toList());
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
