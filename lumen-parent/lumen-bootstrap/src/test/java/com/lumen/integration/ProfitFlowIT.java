package com.lumen.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lumen.common.tenant.TenantContext;
import com.lumen.profit.ProfitErrorCode;
import com.lumen.profit.ProfitException;
import com.lumen.profit.dto.ProfitDtos;
import com.lumen.profit.service.ProfitCostItemService;
import com.lumen.profit.service.ProfitShareRuleService;
import com.lumen.profit.service.ProfitSnapshotService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 4.56 — 分润与成本分摊端到端 IT（真实库 + 真实 outbox）：核算成功 / 分润比例超限失败.
 */
@DisplayName("Profit Flow IT (4.56)")
@TestPropertySource(properties = "lumen.outbox.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ProfitFlowIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final long CUST_A = 956301L;
    private static final long ORIGIN = 956401L;
    private static final long DEST = 956402L;
    private static final String RUN = UUID.randomUUID().toString().substring(0, 8);
    private static final String ORDER_PREFIX = "PFT-IT-" + RUN + "-";
    private static final String RULE_PREFIX = "PFT-RULE-" + RUN + "-";

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper om;
    @Autowired private ProfitCostItemService costItemService;
    @Autowired private ProfitShareRuleService shareRuleService;
    @Autowired private ProfitSnapshotService snapshotService;

    private long baselineOutboxId;

    @BeforeEach
    void setUp() {
        TenantContext.set(TENANT);
        cleanup();
        Long max = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM t_event_outbox", Long.class);
        baselineOutboxId = max == null ? 0L : max;
    }

    @AfterEach
    void tearDown() {
        cleanup();
        jdbc.update("DELETE FROM t_event_outbox WHERE id > ?", baselineOutboxId);
        TenantContext.clear();
    }

    @Test
    @DisplayName("EQUAL 核算：收入/直接+公共成本/最大余数分摊/段毛利/匹配分润/outbox 三键 DONE 无死信")
    void equalAllocationComputeLifecycle() throws Exception {
        long orderId = seedOrder("1", 77L);
        long[] segs = seedSegments(orderId, 501L, 502L);
        long seg1 = segs[0];
        long seg2 = segs[1];
        seedAccrual(orderId, "1000.00", "OPEN");
        seedAccrual(orderId, "500.00", "RELEASED");

        // 成本行：段1 直接成本 100 CNY；公共池 300 CNY + 10 USD × 7.1 = 71 CNY → 公共 371
        ProfitDtos.CreateCostItemRequest c1 = new ProfitDtos.CreateCostItemRequest();
        c1.setOrderId(orderId);
        c1.setSegmentId(seg1);
        c1.setCostType("FREIGHT");
        c1.setAmount(new BigDecimal("100"));
        c1.setCurrencyCode("CNY");
        c1.setExchangeRate(BigDecimal.ONE);
        c1.setRemark("段1 运费");
        ProfitDtos.CostItemVO cost1 = costItemService.create(c1);
        assertThat(cost1.getCostNo()).startsWith("CST");
        assertThat(cost1.getBaseAmount()).isEqualByComparingTo("100.0000");

        ProfitDtos.CreateCostItemRequest c2 = new ProfitDtos.CreateCostItemRequest();
        c2.setOrderId(orderId);
        c2.setCostType("OTHER");
        c2.setAmount(new BigDecimal("300"));
        c2.setCurrencyCode("CNY");
        c2.setExchangeRate(BigDecimal.ONE);
        costItemService.create(c2);

        ProfitDtos.CreateCostItemRequest c3 = new ProfitDtos.CreateCostItemRequest();
        c3.setOrderId(orderId);
        c3.setCostType("WAREHOUSE");
        c3.setAmount(new BigDecimal("10"));
        c3.setCurrencyCode("USD");
        c3.setExchangeRate(new BigDecimal("7.1"));
        ProfitDtos.CostItemVO cost3 = costItemService.create(c3);
        assertThat(cost3.getBaseAmount()).isEqualByComparingTo("71.0000");

        // 分润规则：SALES 77 0.10 匹配；CARRIER 501 0.20 匹配；CARRIER 999 0.50 不匹配
        createRule("S1", "SALES", 77L, "0.10");
        createRule("C1", "CARRIER", 501L, "0.20");
        createRule("C9", "CARRIER", 999L, "0.50");

        ProfitDtos.CreateSnapshotRequest snReq = new ProfitDtos.CreateSnapshotRequest();
        snReq.setOrderId(orderId);
        snReq.setBasis("EQUAL");
        snReq.setRemark("端到端核算");
        ProfitDtos.SnapshotVO created = snapshotService.create(snReq);
        assertThat(created.getStatus()).isEqualTo("PENDING");
        assertThat(created.getSnapshotNo()).startsWith("PFT");
        assertThat(created.getSnapshotVersion()).isEqualTo(1);
        assertThat(created.getCurrencyCode()).isEqualTo("CNY");
        assertThat(created.getFxRate()).isEqualByComparingTo("1.000000");
        assertThat(created.getAllocationItems()).isEmpty();
        assertThat(created.getShareItems()).isEmpty();

        ProfitDtos.SnapshotVO done = snapshotService.compute(created.getId());
        assertThat(done.getStatus()).isEqualTo("COMPLETED");
        assertThat(done.getComputedAt()).isNotNull();
        assertThat(done.getFailReason()).isNull();
        assertThat(done.getRevenueAmount()).isEqualByComparingTo("1000.0000");
        assertThat(done.getCostAmount()).isEqualByComparingTo("471.0000");
        assertThat(done.getGrossProfit()).isEqualByComparingTo("529.0000");
        assertThat(done.getGrossMarginPct()).isEqualByComparingTo("52.9000");
        assertThat(done.getShareTotal()).isEqualByComparingTo("158.7000");
        assertThat(done.getRetainedProfit()).isEqualByComparingTo("370.3000");

        assertThat(done.getAllocationItems()).hasSize(2);
        ProfitDtos.AllocationItemVO a1 = done.getAllocationItems().get(0);
        assertThat(a1.getSegmentId()).isEqualTo(seg1);
        assertThat(a1.getSegmentMode()).isEqualTo("SEA");
        assertThat(a1.getBasisValue()).isEqualByComparingTo("1.0000");
        assertThat(a1.getRatio()).isEqualByComparingTo("0.500000");
        assertThat(a1.getRevenueAllocated()).isEqualByComparingTo("500.0000");
        assertThat(a1.getDirectCost()).isEqualByComparingTo("100.0000");
        assertThat(a1.getSharedCost()).isEqualByComparingTo("185.5000");
        assertThat(a1.getCostAllocated()).isEqualByComparingTo("285.5000");
        assertThat(a1.getGrossProfit()).isEqualByComparingTo("214.5000");
        ProfitDtos.AllocationItemVO a2 = done.getAllocationItems().get(1);
        assertThat(a2.getSegmentId()).isEqualTo(seg2);
        assertThat(a2.getSegmentMode()).isEqualTo("AIR");
        assertThat(a2.getRevenueAllocated()).isEqualByComparingTo("500.0000");
        assertThat(a2.getDirectCost()).isEqualByComparingTo("0.0000");
        assertThat(a2.getSharedCost()).isEqualByComparingTo("185.5000");
        assertThat(a2.getCostAllocated()).isEqualByComparingTo("185.5000");
        assertThat(a2.getGrossProfit()).isEqualByComparingTo("314.5000");

        assertThat(done.getShareItems()).hasSize(2);
        ProfitDtos.ShareItemVO s1 = done.getShareItems().get(0);
        assertThat(s1.getPartnerType()).isEqualTo("SALES");
        assertThat(s1.getPartnerId()).isEqualTo(77L);
        assertThat(s1.getShareBase()).isEqualByComparingTo("529.0000");
        assertThat(s1.getShareRate()).isEqualByComparingTo("0.100000");
        assertThat(s1.getShareAmount()).isEqualByComparingTo("52.9000");
        ProfitDtos.ShareItemVO s2 = done.getShareItems().get(1);
        assertThat(s2.getPartnerType()).isEqualTo("CARRIER");
        assertThat(s2.getPartnerId()).isEqualTo(501L);
        assertThat(s2.getShareRate()).isEqualByComparingTo("0.200000");
        assertThat(s2.getShareAmount()).isEqualByComparingTo("105.8000");

        assertThat(count("t_profit_allocation_item", created.getId())).isEqualTo(2);
        assertThat(count("t_profit_share_item", created.getId())).isEqualTo(2);

        awaitOutboxSettled(5);
        assertThat(outboxCount("profit.cost.recorded", "DONE")).isEqualTo(3);
        assertThat(outboxCount("profit.snapshot.completed", "DONE")).isEqualTo(1);
        assertThat(outboxCount("profit.shared", "DONE")).isEqualTo(1);
        assertThat(outboxCount("profit.cost.recorded", "DEAD_LETTER")).isZero();
        assertThat(outboxCount("profit.snapshot.completed", "DEAD_LETTER")).isZero();
        assertThat(outboxCount("profit.shared", "DEAD_LETTER")).isZero();

        JsonNode costPayload = payload("profit.cost.recorded");
        assertThat(costPayload.get("aggregateType").asText()).isEqualTo("COST_ITEM");
        assertThat(costPayload.get("costType").asText()).isEqualTo("WAREHOUSE");
        assertThat(costPayload.get("baseAmount").decimalValue()).isEqualByComparingTo("71.0000");
        assertThat(costPayload.get("orderId").asLong()).isEqualTo(orderId);

        JsonNode completed = payload("profit.snapshot.completed");
        assertThat(completed.get("tenantId").asLong()).isEqualTo(TENANT);
        assertThat(completed.get("snapshotId").asLong()).isEqualTo(created.getId());
        assertThat(completed.get("orderId").asLong()).isEqualTo(orderId);
        assertThat(completed.get("aggregateType").asText()).isEqualTo("PROFIT_SNAPSHOT");
        assertThat(completed.get("revenueAmount").decimalValue()).isEqualByComparingTo("1000.0000");
        assertThat(completed.get("costAmount").decimalValue()).isEqualByComparingTo("471.0000");
        assertThat(completed.get("grossProfit").decimalValue()).isEqualByComparingTo("529.0000");
        assertThat(completed.get("shareTotal").decimalValue()).isEqualByComparingTo("158.7000");
        assertThat(completed.get("itemCount").asInt()).isEqualTo(2);

        JsonNode shared = payload("profit.shared");
        assertThat(shared.get("snapshotId").asLong()).isEqualTo(created.getId());
        assertThat(shared.get("orderId").asLong()).isEqualTo(orderId);
        assertThat(shared.get("shareTotal").decimalValue()).isEqualByComparingTo("158.7000");
        assertThat(shared.get("shareCount").asInt()).isEqualTo(2);

        assertThatThrownBy(() -> snapshotService.compute(created.getId()))
                .isInstanceOf(ProfitException.class)
                .satisfies(e -> assertThat(((ProfitException) e).getErrorCode())
                        .isEqualTo(ProfitErrorCode.SNAPSHOT_STATE_INVALID));
    }

    @Test
    @DisplayName("分润比例合计 > 100%：compute 落 FAILED + fail_reason、无明细残留、profit.snapshot.failed DONE 无死信")
    void shareRateExceededMarksSnapshotFailed() throws Exception {
        long orderId = seedOrder("2", 88L);
        seedSegments(orderId, 601L, 602L);
        seedAccrual(orderId, "1000.00", "OPEN");

        createRule("FS1", "SALES", 88L, "0.60");
        createRule("FC1", "CARRIER", 601L, "0.50");

        ProfitDtos.CreateSnapshotRequest snReq = new ProfitDtos.CreateSnapshotRequest();
        snReq.setOrderId(orderId);
        snReq.setBasis("EQUAL");
        ProfitDtos.SnapshotVO created = snapshotService.create(snReq);

        ProfitDtos.SnapshotVO failed = snapshotService.compute(created.getId());
        assertThat(failed.getStatus()).isEqualTo("FAILED");
        assertThat(failed.getFailReason()).isEqualTo("分润比例合计超过 100%");
        assertThat(failed.getComputedAt()).isNotNull();
        assertThat(failed.getAllocationItems()).isEmpty();
        assertThat(failed.getShareItems()).isEmpty();

        assertThat(count("t_profit_allocation_item", created.getId())).isZero();
        assertThat(count("t_profit_share_item", created.getId())).isZero();
        String dbStatus = jdbc.queryForObject(
                "SELECT status FROM t_order_profit_snapshot WHERE id=?", String.class, created.getId());
        assertThat(dbStatus).isEqualTo("FAILED");

        awaitOutboxSettled(1);
        assertThat(outboxCount("profit.snapshot.failed", "DONE")).isEqualTo(1);
        assertThat(outboxCount("profit.snapshot.completed", "DONE")).isZero();
        assertThat(outboxCount("profit.snapshot.failed", "DEAD_LETTER")).isZero();
        assertThat(outboxCount("profit.shared", "DONE")).isZero();
        JsonNode failedPayload = payload("profit.snapshot.failed");
        assertThat(failedPayload.get("snapshotId").asLong()).isEqualTo(created.getId());
        assertThat(failedPayload.get("orderId").asLong()).isEqualTo(orderId);
        assertThat(failedPayload.get("failReason").asText()).contains("分润比例合计超过 100%");

        assertThatThrownBy(() -> snapshotService.compute(created.getId()))
                .isInstanceOf(ProfitException.class)
                .satisfies(e -> assertThat(((ProfitException) e).getErrorCode())
                        .isEqualTo(ProfitErrorCode.SNAPSHOT_STATE_INVALID));
    }

    // ---------------------------------------------------------------- helpers

    private void createRule(String tag, String partnerType, long partnerId, String rate) {
        ProfitDtos.CreateShareRuleRequest req = new ProfitDtos.CreateShareRuleRequest();
        req.setRuleName(RULE_PREFIX + tag);
        req.setPartnerType(partnerType);
        req.setPartnerId(partnerId);
        req.setShareRate(new BigDecimal(rate));
        ProfitDtos.ShareRuleVO vo = shareRuleService.create(req);
        assertThat(vo.getStatus()).isEqualTo("ACTIVE");
    }

    private long seedOrder(String tag, long salesId) {
        String orderNo = ORDER_PREFIX + tag;
        jdbc.update("INSERT INTO t_order (tenant_id, order_no, business_type, customer_id, sales_id, "
                        + "trade_direction, incoterms, service_type, origin_port_id, dest_port_id, "
                        + "total_weight_kg, settlement_currency, order_status, created_at) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,NOW(3))",
                TENANT, orderNo, "OCEAN_FCL", CUST_A, salesId, "EXPORT", "FOB", "D2D",
                ORIGIN, DEST, new BigDecimal("100.000"), "CNY", "CONFIRMED");
        Long id = jdbc.queryForObject("SELECT id FROM t_order WHERE order_no=?", Long.class, orderNo);
        assertThat(id).isNotNull();
        return id;
    }

    private long[] seedSegments(long orderId, long carrier1, long carrier2) {
        Long max = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM t_order_segment", Long.class);
        long id1 = (max == null ? 0L : max) + 1;
        long id2 = id1 + 1;
        jdbc.update("INSERT INTO t_order_segment (id, tenant_id, order_id, segment_no, segment_no_label, "
                        + "segment_mode, carrier_id, segment_status, remark) "
                        + "VALUES (?,?,?,?,?,?,?,?,?)",
                id1, TENANT, orderId, 1, "SEG-1", "SEA", carrier1, "IN_TRANSIT", "海运段");
        jdbc.update("INSERT INTO t_order_segment (id, tenant_id, order_id, segment_no, segment_no_label, "
                        + "segment_mode, carrier_id, segment_status, remark) "
                        + "VALUES (?,?,?,?,?,?,?,?,?)",
                id2, TENANT, orderId, 2, "SEG-2", "AIR", carrier2, "PENDING", "空运段");
        return new long[]{id1, id2};
    }

    private void seedAccrual(long orderId, String netAmount, String status) {
        jdbc.update("INSERT INTO t_billing_accrual (tenant_id, source_event_id, business_type, business_id, "
                        + "rule_id, direction, counterparty_id, gross_amount, tax_amount, net_amount, currency, "
                        + "status, payload_json, error_msg, created_at, updated_at, deleted, version) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,NOW(3),NOW(3),0,0)",
                TENANT, "PFT-ACCRUAL-" + UUID.randomUUID(), "ORDER", orderId, 0L, "RECEIVABLE", CUST_A,
                new BigDecimal(netAmount), BigDecimal.ZERO, new BigDecimal(netAmount), "CNY", status,
                null, null);
    }

    private long count(String table, long snapshotId) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM " + table
                + " WHERE snapshot_id=? AND deleted=0", Long.class, snapshotId);
        return n == null ? 0L : n;
    }

    private long outboxCount(String eventType, String status) {
        Long n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_event_outbox WHERE id>? AND event_type=? AND status=?",
                Long.class, baselineOutboxId, eventType, status);
        return n == null ? 0L : n;
    }

    private JsonNode payload(String eventType) throws Exception {
        String raw = jdbc.queryForObject(
                "SELECT payload FROM t_event_outbox WHERE id>? AND event_type=? ORDER BY id DESC LIMIT 1",
                String.class, baselineOutboxId, eventType);
        return om.readTree(raw);
    }

    private void awaitOutboxSettled(int minEvents) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
        while (System.nanoTime() < deadline) {
            Long total = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM t_event_outbox WHERE id>?", Long.class, baselineOutboxId);
            Long pending = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM t_event_outbox WHERE id>? AND status IN ('PENDING','PROCESSING')",
                    Long.class, baselineOutboxId);
            if (total != null && total >= minEvents && (pending == null || pending == 0)) {
                return;
            }
            sleep();
        }
        throw new AssertionError("45s 内 outbox 未派发完成 (minEvents=" + minEvents + ")");
    }

    private static void sleep() {
        try {
            Thread.sleep(200);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private void cleanup() {
        String ordersSub = "SELECT id FROM t_order WHERE order_no LIKE CONCAT(?, '%')";
        jdbc.update("DELETE FROM t_profit_share_item WHERE snapshot_id IN "
                + "(SELECT id FROM t_order_profit_snapshot WHERE order_id IN (" + ordersSub + "))",
                ORDER_PREFIX);
        jdbc.update("DELETE FROM t_profit_allocation_item WHERE snapshot_id IN "
                + "(SELECT id FROM t_order_profit_snapshot WHERE order_id IN (" + ordersSub + "))",
                ORDER_PREFIX);
        jdbc.update("DELETE FROM t_order_profit_snapshot WHERE order_id IN (" + ordersSub + ")",
                ORDER_PREFIX);
        jdbc.update("DELETE FROM t_order_cost_item WHERE order_id IN (" + ordersSub + ")", ORDER_PREFIX);
        jdbc.update("DELETE FROM t_profit_share_rule WHERE rule_name LIKE CONCAT(?, '%')", RULE_PREFIX);
        jdbc.update("DELETE FROM t_order_segment WHERE order_id IN (" + ordersSub + ")", ORDER_PREFIX);
        jdbc.update("DELETE FROM t_billing_accrual WHERE tenant_id=? AND business_type='ORDER' "
                + "AND business_id IN (" + ordersSub + ")", TENANT, ORDER_PREFIX);
        jdbc.update("DELETE FROM t_order WHERE order_no LIKE CONCAT(?, '%')", ORDER_PREFIX);
    }
}
