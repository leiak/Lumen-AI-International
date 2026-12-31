package com.lumen.booking.service;

import com.lumen.booking.BookingErrorCode;
import com.lumen.booking.BookingException;
import com.lumen.booking.dto.SiDtos;
import com.lumen.booking.entity.Booking;
import com.lumen.booking.entity.ShippingInstruction;
import com.lumen.booking.mapper.BookingMapper;
import com.lumen.booking.mapper.ShippingInstructionMapper;
import com.lumen.booking.service.impl.SiServiceImpl;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.numbering.service.NumberGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SiServiceTest {

    @Mock private ShippingInstructionMapper siMapper;
    @Mock private BookingMapper bookingMapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private StateMachineEngine stateMachineEngine;
    @Mock private EventBus eventBus;

    private SiService service;

    @BeforeEach
    void setUp() {
        service = new SiServiceImpl(siMapper, bookingMapper, numberGenerator, stateMachineEngine, eventBus);
        lenient().when(siMapper.update(any(), any())).thenReturn(1);
    }

    @Test
    void createDraft_ok() {
        when(bookingMapper.selectOne(any())).thenReturn(booking());
        when(numberGenerator.generate("SI")).thenReturn("SI-20261205-000001");

        SiDtos.View view = service.createDraft(1L, request());

        assertThat(view.siNo()).isEqualTo("SI-20261205-000001");
        assertThat(view.siStatus()).isEqualTo("DRAFT");
    }

    @Test
    void submit_requiresVgmOrAllowedMethod() {
        ShippingInstruction si = si("DRAFT");
        si.setVgmMethod(null);
        when(siMapper.selectOne(any())).thenReturn(si);

        assertThatThrownBy(() -> service.submit(1L, 300L))
                .isInstanceOfSatisfying(BookingException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(BookingErrorCode.PARAM_INVALID));
    }

    @Test
    void confirm_withoutVgmCert_rejected() {
        when(siMapper.selectOne(any())).thenReturn(si("SUBMITTED"));

        assertThatThrownBy(() -> service.confirm(1L, 300L))
                .isInstanceOfSatisfying(BookingException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(BookingErrorCode.VGM_REQUIRED));
    }

    @Test
    void confirm_withRegistrations_ok() {
        ShippingInstruction si = si("SUBMITTED");
        si.setVgmCertNo("VGM-1");
        when(siMapper.selectOne(any())).thenReturn(si);
        when(bookingMapper.selectOne(any())).thenReturn(booking());

        SiDtos.View view = service.confirm(1L, 300L);

        assertThat(view.siStatus()).isEqualTo("CONFIRMED");
        assertThat(view.vgmCertNo()).isEqualTo("VGM-1");
    }

    @Test
    void reject_recordsReason() {
        when(siMapper.selectOne(any())).thenReturn(si("SUBMITTED"));
        when(bookingMapper.selectOne(any())).thenReturn(booking());

        SiDtos.View view = service.reject(1L, 300L, "重量不符");

        assertThat(view.siStatus()).isEqualTo("REJECTED");
        assertThat(view.rejectReason()).isEqualTo("重量不符");
    }

    @Test
    void listByBooking_returnsRowsWithVgmFields() {
        ShippingInstruction row = si("CONFIRMED");
        row.setVgmCertNo("VGM-1");
        row.setAmsNo("AMS-1");
        row.setEnsNo("ENS-1");
        row.setAfrNo("AFR-1");
        row.setIsrNo("ISR-1");
        row.setIsDangerous(true);
        row.setSubmitAt(LocalDateTime.of(2026, 12, 30, 10, 0));
        row.setConfirmAt(LocalDateTime.of(2026, 12, 30, 11, 0));
        row.setSiCompletedAt(LocalDateTime.of(2026, 12, 31, 9, 0));
        when(siMapper.selectList(any())).thenReturn(List.of(row));

        List<SiDtos.View> views = service.listByBooking(1L, 100L);

        assertThat(views).hasSize(1);
        SiDtos.View v = views.get(0);
        assertThat(v.siNo()).isEqualTo("SI-20261205-000001");
        assertThat(v.vgmWeightKg()).isEqualByComparingTo("20000");
        assertThat(v.vgmMethod()).isEqualTo("WEIGH");
        assertThat(v.vgmCertNo()).isEqualTo("VGM-1");
        assertThat(v.amsNo()).isEqualTo("AMS-1");
        assertThat(v.ensNo()).isEqualTo("ENS-1");
        assertThat(v.afrNo()).isEqualTo("AFR-1");
        assertThat(v.isrNo()).isEqualTo("ISR-1");
        assertThat(v.isDangerous()).isTrue();
        assertThat(v.submitAt()).isEqualTo(LocalDateTime.of(2026, 12, 30, 10, 0));
        assertThat(v.confirmAt()).isEqualTo(LocalDateTime.of(2026, 12, 30, 11, 0));
        assertThat(v.siCompletedAt()).isEqualTo(LocalDateTime.of(2026, 12, 31, 9, 0));
    }

    @Test
    void listByBooking_emptyReturnsEmptyList() {
        when(siMapper.selectList(any())).thenReturn(List.of());

        assertThat(service.listByBooking(1L, 100L)).isEmpty();
    }

    private static Booking booking() {
        Booking row = new Booking();
        row.setId(100L);
        row.setTenantId(1L);
        row.setOrderId(11L);
        return row;
    }

    private static ShippingInstruction si(String status) {
        ShippingInstruction si = new ShippingInstruction();
        si.setId(300L);
        si.setTenantId(1L);
        si.setBookingId(100L);
        si.setSiNo("SI-20261205-000001");
        si.setSiStatus(status);
        si.setVgmWeightKg(new BigDecimal("20000"));
        si.setVgmMethod("WEIGH");
        return si;
    }

    private static SiDtos.CreateRequest request() {
        return new SiDtos.CreateRequest(100L, new BigDecimal("20000"), "WEIGH", "VGM-1",
                null, null, null, null, false);
    }
}
