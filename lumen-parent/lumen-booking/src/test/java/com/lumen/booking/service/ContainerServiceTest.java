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
