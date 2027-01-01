package com.lumen.integration;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.EventOutbox;
import com.lumen.extension.outbox.EventOutboxMapper;
import com.lumen.extension.outbox.OutboxStatus;
import com.lumen.profit.dto.ProfitDtos;
import com.lumen.profit.entity.ProfitSettlement;
import com.lumen.profit.entity.ProfitShareItem;
import com.lumen.profit.entity.ProfitSnapshot;
import com.lumen.profit.mapper.ProfitSettlementMapper;
import com.lumen.profit.mapper.ProfitShareItemMapper;
import com.lumen.profit.mapper.ProfitSnapshotMapper;
import com.lumen.profit.service.ProfitSettlementService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** 4.63 — 分润结算单事件经真实 outbox 派发：4 个事件全部 DONE、无死信。 */
@DisplayName("Profit Settlement Outbox IT (4.63)")
@TestPropertySource(properties = "lumen.outbox.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ProfitSettlementOutboxIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final String RUN = Long.toHexString(System.nanoTime() & 0xFFFF);
    private static final String SNAPSHOT_NO = "PFT-OUT463-" + RUN + "-0001";

    @Autowired private JdbcTemplate jdbc;
    @Autowired private EventOutboxMapper outboxMapper;
    @Autowired private ProfitSettlementService settlementService;
    @Autowired private ProfitSettlementMapper settlementMapper;
    @Autowired private ProfitShareItemMapper shareItemMapper;
    @Autowired private ProfitSnapshotMapper snapshotMapper;

    private Long settlementId;

    @BeforeEach
    void setUp() {
        TenantContext.set(TENANT);
        cleanup();
        seedSnapshotAndShareItem();
    }

    @AfterEach
    void tearDown() {
        cleanup();
        TenantContext.clear();
    }

    @Test
    @DisplayName("create→confirm→pay：3 个事件 outbox 全 DONE 且无死信（含 created/confirmed/paid）")
    void settlementEvents_dispatchWithoutDeadLetter() {
        ProfitDtos.SettlementVO created = settlementService.create(
                tenantOf("CARRIER", 3L), 1L);
        settlementId = created.getId();
        settlementService.confirm(settlementId, 1L);
        settlementService.pay(settlementId, payOf("BK-OUT463-" + RUN), 1L);

        awaitOutboxDone();

        List<EventOutbox> rows = outboxMapper.selectList(new LambdaQueryWrapper<EventOutbox>()
                .eq(EventOutbox::getAggregateType, "PROFIT_SETTLEMENT")
                .eq(EventOutbox::getAggregateId, String.valueOf(settlementId)));
        assertThat(rows).hasSize(3);
        assertThat(rows).allMatch(r -> OutboxStatus.DONE.name().equals(r.getStatus()));
        assertThat(rows).extracting(EventOutbox::getEventType)
                .containsExactlyInAnyOrder(
                        "profit.settlement.created",
                        "profit.settlement.confirmed",
                        "profit.settlement.paid");
    }

    private ProfitDtos.CreateSettlementRequest tenantOf(String partnerType, long partnerId) {
        ProfitDtos.CreateSettlementRequest req = new ProfitDtos.CreateSettlementRequest();
        req.setPartnerType(partnerType);
        req.setPartnerId(partnerId);
        return req;
    }

    private ProfitDtos.PaySettlementRequest payOf(String ref) {
        ProfitDtos.PaySettlementRequest req = new ProfitDtos.PaySettlementRequest();
        req.setPaymentRef(ref);
        return req;
    }

    private void awaitOutboxDone() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < deadline) {
            List<EventOutbox> rows = outboxMapper.selectList(new LambdaQueryWrapper<EventOutbox>()
                    .eq(EventOutbox::getAggregateType, "PROFIT_SETTLEMENT")
                    .eq(EventOutbox::getAggregateId, String.valueOf(settlementId)));
            if (rows.size() >= 3 && rows.stream().allMatch(r -> {
                String status = r.getStatus();
                return OutboxStatus.DONE.name().equals(status)
                        || OutboxStatus.DEAD_LETTER.name().equals(status);
            })) {
                assertThat(rows).as("分润结算事件不能进死信")
                        .allMatch(r -> OutboxStatus.DONE.name().equals(r.getStatus()));
                return;
            }
            try {
                TimeUnit.MILLISECONDS.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        List<EventOutbox> rows = outboxMapper.selectList(new LambdaQueryWrapper<EventOutbox>()
                .eq(EventOutbox::getAggregateType, "PROFIT_SETTLEMENT")
                .eq(EventOutbox::getAggregateId, String.valueOf(settlementId)));
        assertThat(rows).as("30s 内 outbox 应全部终态，实际: %s", rows).hasSize(3);
    }

    private void seedSnapshotAndShareItem() {
        jdbc.update("INSERT INTO t_order_profit_snapshot "
                        + "(tenant_id, snapshot_no, order_id, snapshot_version, basis, status, "
                        + "revenue_amount, cost_amount, gross_profit, gross_margin_pct, share_total, "
                        + "currency_code, created_at, updated_at, deleted, version) "
                        + "VALUES (?, ?, 11, 99, 'EQUAL', 'COMPLETED', 1000.0000, 400.0000, "
                        + "600.0000, 60.0000, 150.0000, 'CNY', NOW(3), NOW(3), 0, 1)",
                TENANT, SNAPSHOT_NO);
        jdbc.update("INSERT INTO t_profit_share_item "
                        + "(tenant_id, snapshot_id, rule_id, partner_type, partner_id, share_base, "
                        + "share_rate, share_amount, created_at, updated_at, deleted, version) "
                        + "SELECT tenant_id, id, 7, 'CARRIER', 3, 600.0000, 0.250000, 150.0000, "
                        + "NOW(3), NOW(3), 0, 1 FROM t_order_profit_snapshot "
                        + "WHERE tenant_id=? AND snapshot_no=?",
                TENANT, SNAPSHOT_NO);
    }

    private void cleanup() {
        jdbc.update("DELETE FROM t_profit_settlement_line WHERE tenant_id=1 AND snapshot_no=?",
                SNAPSHOT_NO);
        jdbc.update("DELETE si FROM t_profit_share_item si "
                + "JOIN t_order_profit_snapshot s ON si.snapshot_id=s.id "
                + "WHERE s.tenant_id=1 AND s.snapshot_no=?", SNAPSHOT_NO);
        jdbc.update("DELETE FROM t_order_profit_snapshot WHERE tenant_id=1 AND snapshot_no=?",
                SNAPSHOT_NO);
        jdbc.update("DELETE sl FROM t_profit_settlement sl "
                + "WHERE sl.tenant_id=1 AND NOT EXISTS (SELECT 1 FROM t_profit_settlement_line l "
                + "WHERE l.settlement_id=sl.id AND l.deleted=0)");
        jdbc.update("DELETE FROM t_event_outbox WHERE aggregate_type='PROFIT_SETTLEMENT'");
    }
}
