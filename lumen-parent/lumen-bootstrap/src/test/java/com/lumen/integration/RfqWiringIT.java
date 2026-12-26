package com.lumen.integration;

import com.lumen.common.tenant.TenantContext;
import com.lumen.procurement.ProcurementErrorCode;
import com.lumen.procurement.ProcurementException;
import com.lumen.procurement.dto.RfqDtos;
import com.lumen.procurement.service.RfqService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 4.52 询比价端到端：创建 → 发布 → 两轮报价 → 对比 → 授标 → 转 PO + outbox. */
@DisplayName("Rfq Wiring IT (4.52)")
@TestPropertySource(properties = "lumen.outbox.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class RfqWiringIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final long S1 = 900001L;
    private static final long S2 = 900002L;
    private static final long S3 = 900003L;
    private static final long S4 = 900004L;
    private static final String SUFFIX = UUID.randomUUID().toString().substring(0, 8);

    @Autowired private JdbcTemplate jdbc;
    @Autowired private RfqService rfqService;

    private final List<Long> rfqIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        TenantContext.set(TENANT);
        clean();
        seedSupplier(S1, "ACTIVE");
        seedSupplier(S2, "ACTIVE");
        seedSupplier(S3, "SUSPENDED");
        seedSupplier(S4, "ACTIVE");
    }

    @AfterEach
    void tearDown() {
        clean();
        TenantContext.clear();
    }

    @Test
    @DisplayName("全流程：两轮报价 → 对比 → 授标 → 转 PO → outbox 全 DONE 无死信")
    void fullLifecycle() {
        RfqDtos.View created = createRfq();
        assertThat(created.rfqStatus()).isEqualTo("DRAFT");
        assertThat(created.currentRound()).isEqualTo(1);
        assertThat(created.items()).hasSize(2);
        assertThat(created.supplierIds()).containsExactly(S1, S2);

        // 未发布不可报价
        assertCode(() -> rfqService.submitQuote(TENANT, created.id(), quoteReq(S1, "2", "3"), 42L),
                ProcurementErrorCode.RFQ_STATE_INVALID);

        assertThat(rfqService.open(TENANT, created.id(), 42L).rfqStatus()).isEqualTo("OPEN");

        // 未受邀供应商报价被拒
        assertCode(() -> rfqService.submitQuote(TENANT, created.id(), quoteReq(S4, "1", "1"), 42L),
                ProcurementErrorCode.RFQ_SUPPLIER_NOT_INVITED);

        // 第 1 轮：S1 报价 10*2+5*3=35，修订后 10*1.5+5*2=25；S2 报 10*1.6+5*1.4=23
        RfqDtos.QuoteView s1r1 = rfqService.submitQuote(TENANT, created.id(),
                quoteReq(S1, "2", "3"), 42L);
        assertThat(s1r1.totalAmount()).isEqualByComparingTo("35.0000");
        assertThat(s1r1.revision()).isEqualTo(1);
        RfqDtos.QuoteView s1r1rev = rfqService.submitQuote(TENANT, created.id(),
                quoteReq(S1, "1.5", "2"), 42L);
        assertThat(s1r1rev.id()).isEqualTo(s1r1.id());
        assertThat(s1r1rev.revision()).isEqualTo(2);
        assertThat(s1r1rev.totalAmount()).isEqualByComparingTo("25.0000");
        RfqDtos.QuoteView s2r1 = rfqService.submitQuote(TENANT, created.id(),
                quoteReq(S2, "1.6", "1.4"), 42L);
        assertThat(s2r1.totalAmount()).isEqualByComparingTo("23.0000");

        // 截止第 1 轮 → 对比排名 S2 < S1
        assertThat(rfqService.closeRound(TENANT, created.id(), 42L).rfqStatus()).isEqualTo("CLOSED");
        RfqDtos.CompareView compare1 = rfqService.compare(TENANT, created.id(), null);
        assertThat(compare1.roundNo()).isEqualTo(1);
        assertThat(compare1.rows()).extracting(RfqDtos.CompareRow::quoteId)
                .containsExactly(s2r1.id(), s1r1.id());
        assertThat(compare1.rows().get(0).rank()).isEqualTo(1);
        assertThat(compare1.rows().get(1).rank()).isEqualTo(2);

        // 第 2 轮：S1 报 10*1.2+5*1.6=20；S2 报 10*1.5+5*1.5=22.5
        RfqDtos.View round2 = rfqService.nextRound(TENANT, created.id(), 42L);
        assertThat(round2.rfqStatus()).isEqualTo("OPEN");
        assertThat(round2.currentRound()).isEqualTo(2);
        RfqDtos.QuoteView s1r2 = rfqService.submitQuote(TENANT, created.id(),
                quoteReq(S1, "1.2", "1.6"), 42L);
        assertThat(s1r2.revision()).isEqualTo(1);
        assertThat(s1r2.totalAmount()).isEqualByComparingTo("20.0000");
        RfqDtos.QuoteView s2r2 = rfqService.submitQuote(TENANT, created.id(),
                quoteReq(S2, "1.5", "1.5"), 42L);
        assertThat(s2r2.totalAmount()).isEqualByComparingTo("22.5000");

        // 第 1 轮报价不可用于第 2 轮授标
        assertThat(rfqService.closeRound(TENANT, created.id(), 42L).rfqStatus()).isEqualTo("CLOSED");
        assertCode(() -> rfqService.award(TENANT, created.id(),
                new RfqDtos.AwardRequest(s2r1.id()), 42L), ProcurementErrorCode.RFQ_QUOTE_NOT_AWARDABLE);

        RfqDtos.View awarded = rfqService.award(TENANT, created.id(),
                new RfqDtos.AwardRequest(s1r2.id()), 42L);
        assertThat(awarded.rfqStatus()).isEqualTo("AWARDED");
        assertThat(awarded.awardedQuoteId()).isEqualTo(s1r2.id());
        assertThat(awarded.awardedSupplierId()).isEqualTo(S1);
        assertThat(awarded.awardedAmount()).isEqualByComparingTo("20.0000");
        assertThat(quoteStatus(s1r2.id())).isEqualTo("AWARDED");
        assertThat(quoteStatus(s2r2.id())).isEqualTo("NOT_AWARDED");

        // 授标后转 DRAFT 采购订单，幂等
        RfqDtos.View converted = rfqService.convertToPo(TENANT, created.id(), 42L);
        assertThat(converted.poId()).isNotNull();
        RfqDtos.View again = rfqService.convertToPo(TENANT, created.id(), 42L);
        assertThat(again.poId()).isEqualTo(converted.poId());
        Long poId = converted.poId();
        String poStatus = jdbc.queryForObject(
                "SELECT po_status FROM t_purchase_order WHERE id=?", String.class, poId);
        assertThat(poStatus).isEqualTo("DRAFT");
        String poRemark = jdbc.queryForObject(
                "SELECT remark FROM t_purchase_order WHERE id=?", String.class, poId);
        assertThat(poRemark).contains(created.rfqNo());
        assertThat(jdbc.queryForObject(
                "SELECT order_amount FROM t_purchase_order WHERE id=?", BigDecimal.class, poId))
                .isEqualByComparingTo("20.0000");
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_purchase_order WHERE pr_id IS NOT NULL AND id=?", Integer.class, poId))
                .isZero();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_purchase_order_item WHERE po_id=? AND quality_status='PENDING' "
                        + "AND received_qty=0", Integer.class, poId)).isEqualTo(2);

        awaitEventsDone();
        List<String> types = jdbc.queryForList(
                "SELECT DISTINCT event_type FROM t_event_outbox WHERE event_type IN "
                        + "('pu.rfqCreated','pu.rfqOpened','pu.rfqQuoteSubmitted','pu.rfqRoundClosed',"
                        + "'pu.rfqAwarded','pu.rfqConverted')", String.class);
        assertThat(types).containsExactlyInAnyOrder("pu.rfqCreated", "pu.rfqOpened",
                "pu.rfqQuoteSubmitted", "pu.rfqRoundClosed", "pu.rfqAwarded", "pu.rfqConverted");
    }

    @Test
    @DisplayName("撤回/无有效报价/取消/未授标转单：状态守卫与事件")
    void withdrawCancelAndGuards() {
        RfqDtos.View created = createRfq();
        rfqService.open(TENANT, created.id(), 42L);
        RfqDtos.QuoteView quoted = rfqService.submitQuote(TENANT, created.id(),
                quoteReq(S1, "2", "3"), 42L);
        assertThat(rfqService.withdrawQuote(TENANT, created.id(), quoted.id(), 42L).quoteStatus())
                .isEqualTo("WITHDRAWN");

        // 撤回后不可再改/重回 SUBMITTED；本轮无有效报价不可截止
        assertCode(() -> rfqService.submitQuote(TENANT, created.id(), quoteReq(S1, "2", "3"), 42L),
                ProcurementErrorCode.RFQ_QUOTE_STATE_INVALID);
        assertCode(() -> rfqService.closeRound(TENANT, created.id(), 42L),
                ProcurementErrorCode.RFQ_NO_QUOTES);
        // 未授标不可转采购订单
        assertCode(() -> rfqService.convertToPo(TENANT, created.id(), 42L),
                ProcurementErrorCode.RFQ_NOT_AWARDED);
        // 停用供应商不可作为受邀方
        assertCode(() -> rfqService.create(TENANT, new RfqDtos.CreateRequest("停用供应商", null, "CNY",
                        null, null, List.of(new RfqDtos.ItemRequest("SKU-A", "物料A", BigDecimal.TEN, "EA")),
                        List.of(S3)), 42L),
                ProcurementErrorCode.SUPPLIER_INACTIVE);

        RfqDtos.View cancelled = rfqService.cancel(TENANT, created.id(), "需求取消", 42L);
        assertThat(cancelled.rfqStatus()).isEqualTo("CANCELLED");
        assertThat(cancelled.cancelReason()).isEqualTo("需求取消");
        // 终态不可再发布/取消
        assertCode(() -> rfqService.open(TENANT, created.id(), 42L),
                ProcurementErrorCode.RFQ_STATE_INVALID);
        assertCode(() -> rfqService.cancel(TENANT, created.id(), "再次取消", 42L),
                ProcurementErrorCode.RFQ_STATE_INVALID);

        awaitEventsDone();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_event_outbox WHERE event_type='pu.rfqQuoteWithdrawn' "
                        + "AND aggregate_type='RFQ_QUOTE' AND status='DONE'", Integer.class)).isGreaterThan(0);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_event_outbox WHERE event_type='pu.rfqCancelled' "
                        + "AND aggregate_type='RFQ' AND status='DONE'", Integer.class)).isGreaterThan(0);
    }

    // ==================== helpers ====================

    private RfqDtos.View createRfq() {
        RfqDtos.View v = rfqService.create(TENANT, new RfqDtos.CreateRequest(
                "4.52 询比价-" + SUFFIX, null, "CNY", null, "验收",
                List.of(new RfqDtos.ItemRequest("SKU-A", "物料A", new BigDecimal("10"), "EA"),
                        new RfqDtos.ItemRequest("SKU-B", "物料B", new BigDecimal("5"), "EA")),
                List.of(S1, S2)), 42L);
        rfqIds.add(v.id());
        return v;
    }

    private static RfqDtos.SubmitQuoteRequest quoteReq(long supplierId, String priceA, String priceB) {
        return new RfqDtos.SubmitQuoteRequest(supplierId, 7, LocalDate.now().plusDays(30), "报价",
                List.of(new RfqDtos.QuoteItemRequest("SKU-A", new BigDecimal(priceA)),
                        new RfqDtos.QuoteItemRequest("SKU-B", new BigDecimal(priceB))));
    }

    private String quoteStatus(long quoteId) {
        return jdbc.queryForObject("SELECT quote_status FROM t_rfq_quote WHERE id=?", String.class, quoteId);
    }

    private void seedSupplier(long id, String status) {
        jdbc.update("INSERT IGNORE INTO t_purchase_supplier "
                + "(id, tenant_id, supplier_no, name, supplier_status, version, deleted) "
                + "VALUES (?, 1, ?, ?, ?, 0, 0)", id, "SUP-RFQ-" + id, "询价测试供应商" + id, status);
    }

    private static void assertCode(Runnable call, ProcurementErrorCode code) {
        assertThatThrownBy(call::run)
                .isInstanceOf(ProcurementException.class)
                .extracting("errorCode").isEqualTo(code);
    }

    private void awaitEventsDone() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
        Integer pending = null;
        while (System.nanoTime() < deadline) {
            pending = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM t_event_outbox WHERE aggregate_type IN ('RFQ','RFQ_QUOTE') "
                            + "AND status IN ('PENDING','PROCESSING')", Integer.class);
            if (pending != null && pending == 0) break;
            try {
                Thread.sleep(250);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        assertThat(pending).as("询比价事件 45s 内应全部派发完成").isZero();
        Integer dead = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_event_outbox WHERE aggregate_type IN ('RFQ','RFQ_QUOTE') "
                        + "AND status='DEAD_LETTER'", Integer.class);
        assertThat(dead).as("不应有询比价事件死信").isZero();
    }

    private void clean() {
        for (Long rfqId : rfqIds) {
            List<Long> poIds = jdbc.queryForList(
                    "SELECT po_id FROM t_rfq WHERE id=? AND po_id IS NOT NULL", Long.class, rfqId);
            for (Long poId : poIds) {
                jdbc.update("DELETE FROM t_purchase_order_item WHERE po_id=?", poId);
                jdbc.update("DELETE FROM t_purchase_order WHERE id=?", poId);
            }
            jdbc.update("DELETE FROM t_event_outbox WHERE aggregate_type='RFQ' AND aggregate_id=?",
                    String.valueOf(rfqId));
            jdbc.update("DELETE FROM t_event_outbox WHERE aggregate_type='RFQ_QUOTE' AND aggregate_id IN "
                    + "(SELECT CAST(id AS CHAR) FROM t_rfq_quote WHERE rfq_id=?)", rfqId);
            jdbc.update("DELETE FROM t_rfq_quote_item WHERE quote_id IN "
                    + "(SELECT id FROM t_rfq_quote WHERE rfq_id=?)", rfqId);
            jdbc.update("DELETE FROM t_rfq_quote WHERE rfq_id=?", rfqId);
            jdbc.update("DELETE FROM t_rfq_supplier WHERE rfq_id=?", rfqId);
            jdbc.update("DELETE FROM t_rfq_item WHERE rfq_id=?", rfqId);
            jdbc.update("DELETE FROM t_rfq WHERE id=?", rfqId);
        }
        rfqIds.clear();
        if (rfqIds.isEmpty()) {
            // 清理固定测试供应商（先确认无残留引用）
            jdbc.update("DELETE FROM t_purchase_supplier WHERE id IN (?,?,?,?)", S1, S2, S3, S4);
        }
    }
}
