package com.lumen.integration;

import com.lumen.booking.service.BookingCutoffScanner;
import com.lumen.common.tenant.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** 4.14 Task 8: 扫描器在「调度线程无租户上下文」下仍能写 flag 与 outbox. */
@DisplayName("BookingCutoff IT")
class BookingCutoffIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final long BOOKING_ID = 993_001L;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private BookingCutoffScanner scanner;

    @BeforeEach
    void seed() {
        jdbc.update("DELETE FROM t_event_outbox WHERE aggregate_type='BOOKING' AND aggregate_id=?",
                String.valueOf(BOOKING_ID));
        jdbc.update("DELETE FROM t_booking WHERE id=?", BOOKING_ID);
        jdbc.update("INSERT INTO t_booking (id, tenant_id, booking_no, order_id, booking_status, "
                        + "booking_channel, request_id, cut_off_at, version) "
                        + "VALUES (?, ?, ?, ?, 'ALLOCATED', 'EMAIL', ?, ?, 0)",
                BOOKING_ID, TENANT, "BK-4.14-CUTOFF-" + BOOKING_ID, 1L,
                "REQ-4.14-CUTOFF-" + BOOKING_ID, LocalDateTime.now().minusHours(2));
        TenantContext.set(TENANT);
    }

    @AfterEach
    void clean() {
        TenantContext.clear();
        jdbc.update("DELETE FROM t_event_outbox WHERE aggregate_type='BOOKING' AND aggregate_id=?",
                String.valueOf(BOOKING_ID));
        jdbc.update("DELETE FROM t_booking WHERE id=?", BOOKING_ID);
    }

    @Test
    @DisplayName("调度上下文扫描过截关订舱：flag 落库 + 一条 outbox 事件")
    void scanAsScheduler_flagsAndPublishes() {
        TenantContext.clear();
        try {
            scanner.scan();
        } finally {
            TenantContext.set(TENANT);
        }

        LocalDateTime flagged = jdbc.queryForObject(
                "SELECT cutoff_flagged_at FROM t_booking WHERE id=?", LocalDateTime.class, BOOKING_ID);
        assertThat(flagged).isNotNull();

        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_event_outbox WHERE event_type='booking.cutoff_passed' "
                        + "AND aggregate_type='BOOKING' AND aggregate_id=?",
                Integer.class, String.valueOf(BOOKING_ID));
        assertThat(count).isEqualTo(1);
    }
}
