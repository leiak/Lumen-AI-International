package com.lumen.booking.service;

import com.lumen.booking.entity.Booking;
import com.lumen.booking.mapper.BookingMapper;
import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.booking.service.impl.BookingServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BookingCutoffScannerTest {

    @Mock private BookingMapper bookingMapper;
    @Mock private EventBus eventBus;
    @Mock private StateMachineEngine stateMachineEngine;

    private BookingCutoffScanner scanner;

    @BeforeEach
    void setUp() {
        scanner = new BookingCutoffScanner(bookingMapper, eventBus, stateMachineEngine);
    }

    @Test
    void overdueBooking_flaggedOnce() {
        Booking row = booking(1L, LocalDateTime.now().minusHours(2));
        when(bookingMapper.selectList(any())).thenReturn(List.of(row));
        when(bookingMapper.update(any(), any())).thenReturn(1, 0, 0, 0, 0);

        scanner.scan();

        verify(eventBus, times(1)).publish(any());
        // 1 次 flag CAS + 1 次 ALLOCATED→CUTOFF_PASSED 状态推进
        verify(bookingMapper, times(2)).update(any(), any());
    }

    @Test
    void alreadyFlagged_skipped() {
        Booking row = booking(1L, LocalDateTime.now().minusHours(2));
        row.setCutoffFlaggedAt(LocalDateTime.now().minusMinutes(30));
        when(bookingMapper.selectList(any())).thenReturn(List.of(row));

        scanner.scan();

        verify(bookingMapper, times(0)).update(any(), any());
        verify(eventBus, times(0)).publish(any());
    }

    @Test
    void singleFailure_doesNotBlockOthers() {
        Booking bad = booking(1L, LocalDateTime.now().minusHours(2));
        Booking good = booking(2L, LocalDateTime.now().minusHours(2));
        when(bookingMapper.selectList(any())).thenReturn(List.of(bad, good));
        when(bookingMapper.update(any(), any()))
                .thenThrow(new RuntimeException("boom"))
                .thenReturn(1, 0, 0, 0);

        scanner.scan();

        verify(eventBus, times(1)).publish(any());
    }

    @Test
    void tenantContext_restoredAfterScan() {
        TenantContext.set(42L);
        when(bookingMapper.selectList(any())).thenReturn(List.of());
        try {
            scanner.scan();
            assertThat(TenantContext.get()).isEqualTo(42L);
        } finally {
            TenantContext.clear();
        }
    }

    private static Booking booking(Long id, LocalDateTime cutOffAt) {
        Booking row = new Booking();
        row.setId(id);
        row.setTenantId(1L);
        row.setOrderId(11L);
        row.setBookingStatus(BookingServiceImpl.ALLOCATED);
        row.setCutOffAt(cutOffAt);
        return row;
    }
}
