package com.lumen.booking.service;

import com.lumen.booking.BookingErrorCode;
import com.lumen.booking.BookingException;
import com.lumen.booking.dto.BookingDtos;
import com.lumen.booking.entity.Booking;
import com.lumen.booking.entity.BookingCargo;
import com.lumen.booking.mapper.BookingCargoMapper;
import com.lumen.booking.mapper.BookingMapper;
import com.lumen.booking.service.impl.BookingServiceImpl;
import com.lumen.booking.service.impl.DefaultBookingPreCheckHook;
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

    private BookingService service;

    @BeforeEach
    void setUp() {
        service = new BookingServiceImpl(bookingMapper, cargoMapper, numberGenerator,
                orderService, new DefaultBookingPreCheckHook());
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
