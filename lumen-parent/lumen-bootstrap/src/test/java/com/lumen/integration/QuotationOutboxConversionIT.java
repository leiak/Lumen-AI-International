package com.lumen.integration;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.EventOutbox;
import com.lumen.extension.outbox.EventOutboxMapper;
import com.lumen.extension.outbox.OutboxStatus;
import com.lumen.quotation.service.QuotationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 4.13-L5 —— 客户采纳 → t_event_outbox → OutboxDispatcher → listener → 建委托单.
 *
 * <p>与直接调 listener 的 QuotationConversionIT 互补：这里验的是真实异步链路。
 * 基类默认关掉后台 poller 避免跨 IT 抢行，本类显式打开并在结束后销毁上下文。
 */
@DisplayName("QuotationOutboxConversion IT")
@TestPropertySource(properties = "lumen.outbox.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class QuotationOutboxConversionIT extends IntegrationBase {

    private static final long QUOTATION_ID = 994_001L;
    private static final long CUSTOMER_ID = 994_011L;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private QuotationService quotationService;
    @Autowired private EventOutboxMapper outboxMapper;

    @BeforeEach
    void setUp() {
        TenantContext.set(1L);
        jdbc.update("INSERT INTO t_quotation (id, tenant_id, quotation_no, customer_id, type, "
                + "origin_port, dest_port, trade_direction, incoterms, service_type, "
                + "quotation_status, approval_status, total_amount, subtotal_amount, discount_amount, "
                + "gross_profit, gross_margin_pct, cost_total, currency_code, valid_days, valid_until, "
                + "fx_from, fx_to, price_locked_at, created_at, updated_at, version, deleted) "
                + "VALUES (?, 1, ?, ?, 'SEA', 'SHA', 'LAX', 'EXPORT', 'FOB', 'P2P', "
                + "'SENT', 'APPROVED', 100.00, 100.00, 0, 20.00, 0.2000, 80.00, 'USD', 7, ?, "
                + "'USD', 'USD', NOW(), NOW(), NOW(), 0, 0)",
            QUOTATION_ID, "QT-4.13-OUTBOX-" + QUOTATION_ID, CUSTOMER_ID,
            LocalDateTime.now().plusDays(1));
        jdbc.update("INSERT INTO t_quotation_item (id, tenant_id, quotation_id, fee_type, fee_name, "
                + "fee_category, calc_basis, qty, unit_price, amount, currency_code, created_at, "
                + "updated_at, version, deleted) VALUES (?, 1, ?, 'OCEAN_FREIGHT', '海运费', "
                + "'BASE', 'TICKET', 1, 100, 100.00, 'USD', NOW(), NOW(), 0, 0)",
            994_021L, QUOTATION_ID);
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM t_order_service_item WHERE order_id IN "
            + "(SELECT id FROM t_order WHERE source_type='QUOTATION' AND source_id=?)", QUOTATION_ID);
        jdbc.update("DELETE FROM t_order_cargo WHERE order_id IN "
            + "(SELECT id FROM t_order WHERE source_type='QUOTATION' AND source_id=?)", QUOTATION_ID);
        jdbc.update("DELETE FROM t_order WHERE source_type='QUOTATION' AND source_id=?", QUOTATION_ID);
        jdbc.update("DELETE FROM t_quotation_item WHERE quotation_id=?", QUOTATION_ID);
        jdbc.update("DELETE FROM t_quotation WHERE id=?", QUOTATION_ID);
        jdbc.update("DELETE FROM t_event_outbox WHERE aggregate_type='QUOTATION' AND aggregate_id=?",
            String.valueOf(QUOTATION_ID));
        TenantContext.clear();
    }

    @Test
    @DisplayName("采纳后 outbox 行 DONE、无死信，listener 建出一张委托单")
    void accept_dispatchesOutboxAndCreatesOrder() {
        quotationService.accept(1L, QUOTATION_ID, CUSTOMER_ID);

        awaitOutboxDone();

        List<Long> orders = jdbc.queryForList(
            "SELECT id FROM t_order WHERE source_type='QUOTATION' AND source_id=?",
            Long.class, QUOTATION_ID);
        assertThat(orders).hasSize(1);
        String status = jdbc.queryForObject(
            "SELECT quotation_status FROM t_quotation WHERE id=?", String.class, QUOTATION_ID);
        assertThat(status).isEqualTo("ACCEPTED");
    }

    private void awaitOutboxDone() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < deadline) {
            List<EventOutbox> rows = outboxMapper.selectList(new LambdaQueryWrapper<EventOutbox>()
                .eq(EventOutbox::getAggregateType, "QUOTATION")
                .eq(EventOutbox::getAggregateId, String.valueOf(QUOTATION_ID)));
            if (!rows.isEmpty() && rows.stream().allMatch(r -> {
                String s = r.getStatus();
                return OutboxStatus.DONE.name().equals(s) || OutboxStatus.DEAD_LETTER.name().equals(s);
            })) {
                assertThat(rows).as("报价事件不能进死信")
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
        throw new AssertionError("quotation.accepted outbox 行 30s 内未派发完成");
    }
}
