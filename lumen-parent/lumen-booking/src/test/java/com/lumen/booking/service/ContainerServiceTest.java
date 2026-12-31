package com.lumen.booking.service;

import com.lumen.booking.BookingErrorCode;
import com.lumen.booking.BookingException;
import com.lumen.booking.dto.ContainerDtos;
import com.lumen.booking.entity.BillOfLading;
import com.lumen.booking.entity.Booking;
import com.lumen.booking.entity.Container;
import com.lumen.booking.mapper.BillOfLadingMapper;
import com.lumen.booking.mapper.BookingMapper;
import com.lumen.booking.mapper.ContainerMapper;
import com.lumen.booking.service.impl.ContainerServiceImpl;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.extension.state.StateMachineException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ContainerServiceTest {

    @Mock private ContainerMapper containerMapper;
    @Mock private BookingMapper bookingMapper;
    @Mock private BillOfLadingMapper blMapper;
    @Mock private StateMachineEngine stateMachineEngine;
    @Mock private EventBus eventBus;

    private ContainerService service;

    @BeforeEach
    void setUp() {
        service = new ContainerServiceImpl(containerMapper, bookingMapper, blMapper,
                stateMachineEngine, eventBus);
        lenient().when(containerMapper.update(any(), any())).thenReturn(1);
    }

    @Test
    void create_withCarrierContainerNo_ok() {
        ContainerDtos.View view = service.create(1L, request());

        assertThat(view.containerNo()).isEqualTo("MSKU1234567");
        assertThat(view.currentStatus()).isEqualTo("PRE_PICKUP");
    }

    @Test
    void duplicateContainerNo_rejected() {
        when(containerMapper.insert(org.mockito.ArgumentMatchers.<Container>any()))
                .thenThrow(new DuplicateKeyException("dup"));

        assertThatThrownBy(() -> service.create(1L, request()))
                .isInstanceOfSatisfying(BookingException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(BookingErrorCode.STATE_TRANSITION_INVALID));
    }

    @Test
    void stuffed_requiresPicked() {
        when(containerMapper.selectOne(any())).thenReturn(container("PRE_PICKUP"));
        org.mockito.Mockito.doThrow(new StateMachineException("illegal"))
                .when(stateMachineEngine).assertTransition(any(), any(), any());

        assertThatThrownBy(() -> service.transition(1L, 400L, "stuff", null))
                .isInstanceOfSatisfying(BookingException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(BookingErrorCode.STATE_TRANSITION_INVALID));
    }

    @Test
    void gatedIn_requiresStuffedAndBlConfirmed() {
        Container row = container("STUFFED");
        row.setBlId(200L);
        when(containerMapper.selectOne(any())).thenReturn(row);
        BillOfLading bl = new BillOfLading();
        bl.setId(200L);
        bl.setTenantId(1L);
        bl.setBlStatus("DRAFT");
        when(blMapper.selectOne(any())).thenReturn(bl);

        assertThatThrownBy(() -> service.transition(1L, 400L, "gate_in", null))
                .isInstanceOfSatisfying(BookingException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(BookingErrorCode.SI_NOT_CONFIRMED));
    }

    @Test
    void loaded_publishesMilestone() {
        when(containerMapper.selectOne(any())).thenReturn(container("GATED_IN"));
        when(bookingMapper.selectOne(any())).thenReturn(booking());

        ContainerDtos.View view = service.transition(1L, 400L, "load", "装船");

        assertThat(view.currentStatus()).isEqualTo("LOADED");
        verify(eventBus, times(2)).publish(any());
    }

    @Test
    void listByBooking_returnsRowsWithEquipmentFields() {
        Container row = container("LOADED");
        row.setBlId(200L);
        row.setContainerTypeCode("40HC");
        row.setSealNo("S1");
        row.setCarrierId(21L);
        row.setVesselName("EVER GIVEN");
        row.setVoyageNo("001E");
        row.setEtd(LocalDate.of(2026, 12, 25));
        row.setEta(LocalDate.of(2027, 1, 8));
        row.setGateInAt(LocalDateTime.of(2026, 12, 20, 8, 0));
        row.setLoadedAt(LocalDateTime.of(2026, 12, 21, 9, 0));
        when(containerMapper.selectList(any())).thenReturn(List.of(row));

        List<ContainerDtos.View> views = service.listByBooking(1L, 100L);

        assertThat(views).hasSize(1);
        ContainerDtos.View v = views.get(0);
        assertThat(v.containerNo()).isEqualTo("MSKU1234567");
        assertThat(v.blId()).isEqualTo(200L);
        assertThat(v.currentStatus()).isEqualTo("LOADED");
        assertThat(v.containerTypeCode()).isEqualTo("40HC");
        assertThat(v.sealNo()).isEqualTo("S1");
        assertThat(v.carrierId()).isEqualTo(21L);
        assertThat(v.vesselName()).isEqualTo("EVER GIVEN");
        assertThat(v.voyageNo()).isEqualTo("001E");
        assertThat(v.etd()).isEqualTo(LocalDate.of(2026, 12, 25));
        assertThat(v.eta()).isEqualTo(LocalDate.of(2027, 1, 8));
        assertThat(v.gateInAt()).isEqualTo(LocalDateTime.of(2026, 12, 20, 8, 0));
        assertThat(v.loadedAt()).isEqualTo(LocalDateTime.of(2026, 12, 21, 9, 0));
        assertThat(v.dischargedAt()).isNull();
    }

    @Test
    void listByBooking_emptyReturnsEmptyList() {
        when(containerMapper.selectList(any())).thenReturn(List.of());

        assertThat(service.listByBooking(1L, 100L)).isEmpty();
    }

    private static Booking booking() {
        Booking row = new Booking();
        row.setId(100L);
        row.setTenantId(1L);
        row.setOrderId(11L);
        return row;
    }

    private static Container container(String status) {
        Container row = new Container();
        row.setId(400L);
        row.setTenantId(1L);
        row.setBookingId(100L);
        row.setContainerNo("MSKU1234567");
        row.setCurrentStatus(status);
        return row;
    }

    private static ContainerDtos.CreateRequest request() {
        return new ContainerDtos.CreateRequest(100L, "MSKU1234567", null, "40HC", "S1",
                21L, "EVER GIVEN", "001E", null, null);
    }
}
