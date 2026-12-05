package com.lumen.integration;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.booking.service.BookingService;
import com.lumen.booking.service.BlService;
import com.lumen.booking.service.ContainerService;
import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.EventOutbox;
import com.lumen.extension.outbox.EventOutboxMapper;
import com.lumen.extension.outbox.OutboxStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** 4.14-T9: 订舱全链路事件经真实 outbox 派发，无死信、不改委托单状态. */
@DisplayName("BookingOutbox IT")
@TestPropertySource(properties = "lumen.outbox.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class BookingOutboxIT extends IntegrationBase {

    private static final long BOOKING_ID = 995_001L;
    private static final long BL_ID = 995_031L;
    private static final long CONTAINER_ID = 995_041L;
    private static final long TENANT = 1L;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private EventOutboxMapper outboxMapper;
    @Autowired private BookingService bookingService;
    @Autowired private BlService blService;
    @Autowired private ContainerService containerService;

    @BeforeEach
    void seed() {
        TenantContext.set(TENANT);
        jdbc.update("DELETE FROM t_event_outbox WHERE aggregate_type='BOOKING' AND aggregate_id=?",
                String.valueOf(BOOKING_ID));
        jdbc.update("DELETE FROM t_container WHERE id=?", CONTAINER_ID);
        jdbc.update("DELETE FROM t_bill_of_lading WHERE id=?", BL_ID);
        jdbc.update("DELETE FROM t_shipping_instruction WHERE booking_id=?", BOOKING_ID);
        jdbc.update("DELETE FROM t_booking_cargo WHERE booking_id=?", BOOKING_ID);
        jdbc.update("DELETE FROM t_booking WHERE id=?", BOOKING_ID);

        jdbc.update("INSERT INTO t_booking (id, tenant_id, booking_no, order_id, booking_status, "
                        + "booking_channel, request_id, gateway_attempts, version) "
                        + "VALUES (?, 1, ?, 1, 'PENDING', 'EMAIL', ?, 0, 0)",
                BOOKING_ID, "BK-4.14-OUTBOX-" + BOOKING_ID, "REQ-4.14-OUTBOX-" + BOOKING_ID);
        jdbc.update("INSERT INTO t_booking_cargo (id, tenant_id, booking_id, container_no, qty, "
                        + "weight_kg, volume_cbm, version) VALUES (?, 1, ?, 'MSKU4.14', 1, 20000, 60, 0)",
                995_011L, BOOKING_ID);
        jdbc.update("INSERT INTO t_shipping_instruction (id, tenant_id, si_no, booking_id, si_status, "
                        + "vgm_weight_kg, vgm_method, vgm_cert_no, version) "
                        + "VALUES (?, 1, ?, ?, 'CONFIRMED', 20000, 'WEIGH', 'VGM-4.14', 0)",
                995_021L, "SI-4.14-OUTBOX-" + BOOKING_ID, BOOKING_ID);
        jdbc.update("INSERT INTO t_bill_of_lading (id, tenant_id, bl_no, booking_id, order_id, "
                        + "bl_status, release_type, version) VALUES (?, 1, ?, ?, 1, 'CONFIRMED', 'ORIGINAL', 0)",
                BL_ID, "BL-4.14-OUTBOX-" + BOOKING_ID, BOOKING_ID);
        jdbc.update("INSERT INTO t_container (id, tenant_id, container_no, booking_id, bl_id, "
                        + "current_status, version) VALUES (?, 1, ?, ?, ?, 'GATED_IN', 0)",
                CONTAINER_ID, "MSKU4.14", BOOKING_ID, BL_ID);
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM t_event_outbox WHERE aggregate_type='BOOKING' AND aggregate_id=?",
                String.valueOf(BOOKING_ID));
        jdbc.update("DELETE FROM t_container WHERE id=?", CONTAINER_ID);
        jdbc.update("DELETE FROM t_bill_of_lading WHERE id=?", BL_ID);
        jdbc.update("DELETE FROM t_shipping_instruction WHERE booking_id=?", BOOKING_ID);
        jdbc.update("DELETE FROM t_booking_cargo WHERE booking_id=?", BOOKING_ID);
        jdbc.update("DELETE FROM t_booking WHERE id=?", BOOKING_ID);
        TenantContext.clear();
    }

    @Test
    @DisplayName("submit→ack→confirm→allocate→issue→load：outbox 全 DONE 且无死信")
    void bookingEvents_dispatchWithoutDeadLetter() {
        bookingService.submit(TENANT, BOOKING_ID);
        bookingService.acknowledge(TENANT, BOOKING_ID, "SO-4.14-OUTBOX");
        bookingService.confirm(TENANT, BOOKING_ID);
        bookingService.allocate(TENANT, BOOKING_ID, "40HC");
        blService.issue(TENANT, BL_ID, LocalDate.now());
        containerService.transition(TENANT, CONTAINER_ID, "load", "装船");

        awaitOutboxDone();

        Integer converted = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_order WHERE source_type='BOOKING' AND source_id=?",
                Integer.class, BOOKING_ID);
        assertThat(converted).isZero();
    }

    private void awaitOutboxDone() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < deadline) {
            List<EventOutbox> rows = outboxMapper.selectList(new LambdaQueryWrapper<EventOutbox>()
                    .eq(EventOutbox::getAggregateType, "BOOKING")
                    .eq(EventOutbox::getAggregateId, String.valueOf(BOOKING_ID)));
            if (rows.size() >= 7 && rows.stream().allMatch(r -> {
                String status = r.getStatus();
                return OutboxStatus.DONE.name().equals(status)
                        || OutboxStatus.DEAD_LETTER.name().equals(status);
            })) {
                assertThat(rows).as("订舱域事件不能进死信")
                        .allMatch(r -> OutboxStatus.DONE.name().equals(r.getStatus()));
                return;
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
        throw new AssertionError("订舱事件 outbox 30s 内未派发完成");
    }
}
