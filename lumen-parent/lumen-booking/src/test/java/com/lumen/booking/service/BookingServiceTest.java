package com.lumen.booking.service;

import com.lumen.booking.BookingErrorCode;
import com.lumen.booking.BookingException;
import com.lumen.booking.dto.BookingDtos;
import com.lumen.booking.dto.BookingGatewayDtos.BookingAck;
import com.lumen.booking.entity.Booking;
import com.lumen.booking.entity.BookingCargo;
import com.lumen.booking.mapper.BookingCargoMapper;
import com.lumen.booking.mapper.BookingMapper;
import com.lumen.booking.service.impl.BookingServiceImpl;
import com.lumen.booking.service.impl.DefaultBookingPreCheckHook;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.extension.state.StateMachineException;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.order.dto.OrderDetailView;
import com.lumen.order.service.OrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BookingServiceTest {

    @Mock private BookingMapper bookingMapper;
    @Mock private BookingCargoMapper cargoMapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private OrderService orderService;
    @Mock private OrderDetailView order;
    @Mock private BookingChannelGateway gateway;
    @Mock private StateMachineEngine stateMachineEngine;
    @Mock private EventBus eventBus;

    private BookingService service;

    @BeforeEach
    void setUp() {
        service = new BookingServiceImpl(bookingMapper, cargoMapper, numberGenerator,
                orderService, new DefaultBookingPreCheckHook(), gateway, stateMachineEngine, eventBus);
        org.mockito.Mockito.lenient().when(bookingMapper.update(any(), any())).thenReturn(1);
    }

    @Test
    void create_generatesBkNo_andStartsPending() {
        when(orderService.get(11L)).thenReturn(order);
        when(order.orderStatus()).thenReturn("CONFIRMED");
        when(numberGenerator.generate("BK")).thenReturn("BK-20261205-000001");

        BookingDtos.View view = service.create(1L, request(false, "REQ-1"));

        assertThat(view.bookingNo()).isEqualTo("BK-20261205-000001");
        assertThat(view.bookingStatus()).isEqualTo("PENDING");
        assertThat(view.requestId()).isEqualTo("REQ-1");
        ArgumentCaptor<Booking> captor = ArgumentCaptor.forClass(Booking.class);
        verify(bookingMapper).insert(captor.capture());
        assertThat(captor.getValue().getOrderId()).isEqualTo(11L);
        assertThat(captor.getValue().getBookingStatus()).isEqualTo("PENDING");
    }

    @Test
    void create_persistsCargoRows() {
        when(orderService.get(11L)).thenReturn(order);
        when(order.orderStatus()).thenReturn("IN_OPERATION");
        when(numberGenerator.generate("BK")).thenReturn("BK-20261205-000002");

        service.create(1L, request(false, "REQ-2"));

        ArgumentCaptor<BookingCargo> captor = ArgumentCaptor.forClass(BookingCargo.class);
        verify(cargoMapper, times(2)).insert(captor.capture());
        assertThat(captor.getAllValues()).extracting(BookingCargo::getContainerNo)
                .containsExactly("MSKU1", "MSKU2");
    }

    @Test
    void create_rejectsUnconfirmedOrder() {
        when(orderService.get(11L)).thenReturn(order);
        when(order.orderStatus()).thenReturn("DRAFT");

        assertThatThrownBy(() -> service.create(1L, request(false, "REQ-3")))
                .isInstanceOfSatisfying(BookingException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(BookingErrorCode.ORDER_NOT_CONFIRMED));
    }

    @Test
    void create_dangerousWithoutUnNo_rejected() {
        when(orderService.get(11L)).thenReturn(order);
        when(order.orderStatus()).thenReturn("CONFIRMED");

        assertThatThrownBy(() -> service.create(1L, request(true, "REQ-4")))
                .isInstanceOfSatisfying(BookingException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(BookingErrorCode.DGR_REQUIRED));
    }

    @Test
    void create_duplicateRequestId_rejected() {
        when(orderService.get(11L)).thenReturn(order);
        when(order.orderStatus()).thenReturn("CONFIRMED");
        when(numberGenerator.generate("BK")).thenReturn("BK-20261205-000005");
        when(bookingMapper.insert(any(Booking.class))).thenThrow(new DuplicateKeyException("dup"));

        assertThatThrownBy(() -> service.create(1L, request(false, "REQ-5")))
                .isInstanceOfSatisfying(BookingException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(BookingErrorCode.REQUEST_ID_DUPLICATED));
    }

    @Test
    void submit_callsGatewayOnce() {
        when(bookingMapper.selectOne(any())).thenReturn(booking("PENDING"));
        when(gateway.submit(any())).thenReturn(new BookingAck(true, "SO-1", null));

        BookingDtos.View view = service.submit(1L, 100L);

        assertThat(view.bookingStatus()).isEqualTo("APPLYING");
        assertThat(view.bookingConfirmNo()).isEqualTo("SO-1");
        verify(gateway, times(1)).submit(any());
        verify(eventBus, times(1)).publish(any());
    }

    @Test
    void acknowledge_setsConfirmNo() {
        when(bookingMapper.selectOne(any())).thenReturn(booking("APPLYING"));

        BookingDtos.View view = service.acknowledge(1L, 100L, "SO-2");

        assertThat(view.bookingStatus()).isEqualTo("BOOKED");
        assertThat(view.bookingConfirmNo()).isEqualTo("SO-2");
        verify(eventBus, times(1)).publish(any());
    }

    @Test
    void acknowledge_rejectWithoutConfirmNo_failed() {
        assertThatThrownBy(() -> service.acknowledge(1L, 100L, "  "))
                .isInstanceOfSatisfying(BookingException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(BookingErrorCode.PARAM_INVALID));
    }

    @Test
    void illegalTransition_returns409() {
        when(bookingMapper.selectOne(any())).thenReturn(booking("PENDING"));
        org.mockito.Mockito.doThrow(new StateMachineException("illegal"))
                .when(stateMachineEngine).assertTransition(any(), any(), any());

        assertThatThrownBy(() -> service.acknowledge(1L, 100L, "SO-3"))
                .isInstanceOfSatisfying(BookingException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(BookingErrorCode.STATE_TRANSITION_INVALID));
    }

    @Test
    void duplicateRequestId_doesNotRecallGateway() {
        Booking row = booking("APPLYING");
        row.setGatewayAttempts(1);
        when(bookingMapper.selectOne(any())).thenReturn(row);

        service.submit(1L, 100L);

        verify(gateway, times(0)).submit(any());
    }

    private static Booking booking(String status) {
        Booking row = new Booking();
        row.setId(100L);
        row.setTenantId(1L);
        row.setOrderId(11L);
        row.setBookingNo("BK-20261205-000001");
        row.setRequestId("REQ-1");
        row.setBookingChannel("EMAIL");
        row.setBookingStatus(status);
        row.setGatewayAttempts(0);
        return row;
    }

    private static BookingDtos.CreateRequest request(boolean dangerous, String requestId) {
        return new BookingDtos.CreateRequest(
                11L, 21L, "EVER GIVEN", "001E", "SHA", "LAX",
                LocalDate.now().plusDays(10), LocalDate.now().plusDays(25),
                null, null, null, null, null,
                "EMAIL", "CT-1", requestId, "remark",
                List.of(
                        new BookingDtos.CargoRequest("MSKU1", "S1", "40HC",
                                BigDecimal.ONE, new BigDecimal("20000"), new BigDecimal("60"),
                                "M1", "cargo 1", dangerous, dangerous ? null : "UN1234", "DGR-1"),
                        new BookingDtos.CargoRequest("MSKU2", "S2", "40HC",
                                BigDecimal.ONE, new BigDecimal("21000"), new BigDecimal("61"),
                                "M2", "cargo 2", false, null, null)));
    }
}
