package com.lumen.integration;

import com.lumen.common.tenant.TenantContext;
import com.lumen.dispatch.dto.DeliveryOrderDtos.RaiseExceptionRequest;
import com.lumen.dispatch.entity.WmsDeliveryException;
import com.lumen.dispatch.event.DeliveryExceptionStateChangedEvent;
import com.lumen.dispatch.service.DeliveryOrderService;
import com.lumen.extension.outbox.OutboxStatus;
import com.lumen.handling.dto.HandlingDtos;
import com.lumen.handling.service.TransshipmentService;
import com.lumen.reverse.ReverseErrorCode;
import com.lumen.reverse.ReverseException;
import com.lumen.reverse.dto.ReverseDtos;
import com.lumen.reverse.service.ReturnClosureService;
import com.lumen.reverse.service.ReturnOrderService;
import com.lumen.reverse.service.ReturnRequestService;
import com.lumen.segment.dto.SegmentDtos;
import com.lumen.segment.service.SegmentService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 4.53 — 派送拒签 → 逆向退运 → 段/转运异常联动端到端 IT（真实 outbox）.
 */
@DisplayName("Reverse Reject Linkage IT (4.53)")
@TestPropertySource(properties = "lumen.outbox.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ReverseRejectLinkageIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final long ORDER_ID = 953001L;
    private static final long DELIVERY_ID_1 = 953101L;
    private static final long DELIVERY_ID_2 = 953102L;
    private static final long DELIVERY_ID_3 = 953103L;
    private static final String SUFFIX = UUID.randomUUID().toString().substring(0, 8);

    @Autowired private JdbcTemplate jdbc;
    @Autowired private DeliveryOrderService deliveryOrderService;
    @Autowired private SegmentService segmentService;
    @Autowired private TransshipmentService transshipmentService;
    @Autowired private ReturnRequestService requestService;
    @Autowired private ReturnOrderService orderService;
    @Autowired private ReturnClosureService closureService;
    @Autowired private ApplicationEventPublisher publisher;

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
    @DisplayName("REJECTED 新建 → 自动 REJECT 退运 EXECUTING + 逆向单 + 段取消/异常 + 转运异常；重放幂等")
    void deliveryRejectTriggersReturnAndLinkage_idempotentReplay() {
        insertOrder("CONFIRMED");
        SegmentDtos.View segPending = createSegment(1, "PENDING");
        SegmentDtos.View segActive = createSegment(2, "IN_TRANSIT");
        SegmentDtos.View segDone = createSegment(3, "DELIVERED");
        HandlingDtos.TaskView tsPending = createTask(1, 0);
        HandlingDtos.TaskView tsArrived = createTask(2, 1);
        HandlingDtos.TaskView tsLoading = createTask(3, 2);
        HandlingDtos.TaskView tsDeparted = createTask(4, 4);

        String orderStatusBefore = status("SELECT order_status FROM t_order WHERE id=?", ORDER_ID);
        insertDelivery(DELIVERY_ID_1, ORDER_ID, 999L, "ENROUTE");
        WmsDeliveryException ex = raiseException(DELIVERY_ID_1, "REJECTED", "客户拒签");

        String requestId = "REJECT-DLV:" + ex.getId();
        awaitLinkage(requestId);

        // 1) 退货申请：REJECT / REJECTED 自动审批 / EXECUTING / 逆向单已生成
        assertThat(status("SELECT request_status FROM t_return_request WHERE request_id=?", requestId))
                .isEqualTo("EXECUTING");
        assertThat(status("SELECT return_type FROM t_return_request WHERE request_id=?", requestId))
                .isEqualTo("REJECT");
        assertThat(status("SELECT reason_code FROM t_return_request WHERE request_id=?", requestId))
                .isEqualTo("DELIVERY_REJECT");
        assertThat(status("SELECT reason FROM t_return_request WHERE request_id=?", requestId))
                .isEqualTo("客户拒签");
        assertThat(status("SELECT approver_id FROM t_return_request WHERE request_id=?", requestId))
                .isEqualTo("0");
        Long returnOrderId = jdbc.queryForObject(
                "SELECT return_order_id FROM t_return_request WHERE request_id=?", Long.class, requestId);
        assertThat(returnOrderId).isNotNull();
        assertThat(status("SELECT return_order_status FROM t_return_order WHERE id=?", returnOrderId))
                .isEqualTo("PENDING_RECEIVE");

        // 2) 段：PENDING→CANCELLED，IN_TRANSIT→EXCEPTION，DELIVERED 不动
        assertThat(status("SELECT segment_status FROM t_order_segment WHERE id=?", segPending.id()))
                .isEqualTo("CANCELLED");
        assertThat(status("SELECT segment_status FROM t_order_segment WHERE id=?", segActive.id()))
                .isEqualTo("EXCEPTION");
        assertThat(status("SELECT segment_status FROM t_order_segment WHERE id=?", segDone.id()))
                .isEqualTo("DELIVERED");

        // 3) 转运：PENDING/ARRIVED/LOADING→EXCEPTION，DEPARTED 不动
        assertThat(status("SELECT ts_status FROM t_transshipment_task WHERE id=?", tsPending.id()))
                .isEqualTo("EXCEPTION");
        assertThat(status("SELECT ts_status FROM t_transshipment_task WHERE id=?", tsArrived.id()))
                .isEqualTo("EXCEPTION");
        assertThat(status("SELECT ts_status FROM t_transshipment_task WHERE id=?", tsLoading.id()))
                .isEqualTo("EXCEPTION");
        assertThat(status("SELECT ts_status FROM t_transshipment_task WHERE id=?", tsDeparted.id()))
                .isEqualTo("DEPARTED");

        // 4) 委托单不被改写；outbox 无死信且事件齐备
        assertThat(status("SELECT order_status FROM t_order WHERE id=?", ORDER_ID)).isEqualTo(orderStatusBefore);
        assertThat(count("SELECT COUNT(*) FROM t_event_outbox WHERE id>? AND status=?",
                baselineOutboxId, OutboxStatus.DEAD_LETTER.name())).isZero();
        assertThat(count("SELECT COUNT(*) FROM t_event_outbox WHERE id>? AND event_type=?", baselineOutboxId,
                "delivery_exception.state_changed")).isGreaterThanOrEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM t_event_outbox WHERE id>? AND event_type=?", baselineOutboxId,
                "rv.requested")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM t_event_outbox WHERE id>? AND event_type=?", baselineOutboxId,
                "rv.approved")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM t_event_outbox WHERE id>? AND event_type=?", baselineOutboxId,
                "rv.executing")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM t_event_outbox WHERE id>? AND event_type=?", baselineOutboxId,
                "segment.cancelled")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM t_event_outbox WHERE id>? AND event_type=?", baselineOutboxId,
                "segment.exception")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM t_event_outbox WHERE id>? AND event_type=?", baselineOutboxId,
                "ts.exception")).isEqualTo(3);

        // 5) 重放同一拒签事件：不重复建单/不重复迁移/不重复发事件
        long outboxBeforeReplay = count("SELECT COUNT(*) FROM t_event_outbox WHERE id>?", baselineOutboxId);
        publisher.publishEvent(new DeliveryExceptionStateChangedEvent(TENANT, ex.getId(), DELIVERY_ID_1,
                "REJECTED", null, "OPEN", "create", null, "客户拒签", "replay"));
        assertThat(count("SELECT COUNT(*) FROM t_return_request WHERE request_id=?", requestId)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM t_return_order WHERE request_ref=(SELECT id FROM t_return_request WHERE request_id=?)",
                requestId)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM t_event_outbox WHERE id>?", baselineOutboxId))
                .isEqualTo(outboxBeforeReplay);
        assertThat(status("SELECT segment_status FROM t_order_segment WHERE id=?", segPending.id()))
                .isEqualTo("CANCELLED");
        assertThat(status("SELECT segment_status FROM t_order_segment WHERE id=?", segActive.id()))
                .isEqualTo("EXCEPTION");
        assertThat(status("SELECT ts_status FROM t_transshipment_task WHERE id=?", tsPending.id()))
                .isEqualTo("EXCEPTION");
    }

    @Test
    @DisplayName("非 REJECTED（DAMAGE）派送异常不触发退运联动")
    void nonRejectedExceptionDoesNotTrigger() {
        insertOrder("CONFIRMED");
        SegmentDtos.View segActive = createSegment(1, "IN_TRANSIT");
        insertDelivery(DELIVERY_ID_2, ORDER_ID, 999L, "ENROUTE");
        WmsDeliveryException ex = raiseException(DELIVERY_ID_2, "DAMAGE", "外箱破损");
        awaitOutboxSettled();
        // 等待完成后确认：事件已派发但未建退运申请、段保持原状
        assertThat(count("SELECT COUNT(*) FROM t_return_request WHERE order_id=?", ORDER_ID)).isZero();
        assertThat(count("SELECT COUNT(*) FROM t_event_outbox WHERE id>? AND status=?", baselineOutboxId,
                OutboxStatus.DEAD_LETTER.name())).isZero();
        assertThat(status("SELECT segment_status FROM t_order_segment WHERE id=?", segActive.id()))
                .isEqualTo("IN_TRANSIT");
        assertThat(count("SELECT COUNT(*) FROM t_event_outbox WHERE id>? AND aggregate_id=? AND event_type=?",
                baselineOutboxId, String.valueOf(ex.getId()), "delivery_exception.state_changed")).isEqualTo(1);
    }

    @Test
    @DisplayName("派送单未关联委托单 → 拒签事件跳过，不建退运申请且无死信")
    void deliveryWithoutFreightOrderSkips() {
        insertDelivery(DELIVERY_ID_3, null, 999L, "ENROUTE");
        WmsDeliveryException ex = raiseException(DELIVERY_ID_3, "REJECTED", "客户拒签");
        awaitOutboxSettled();
        assertThat(count("SELECT COUNT(*) FROM t_return_request WHERE request_id=?", "REJECT-DLV:" + ex.getId()))
                .isZero();
        assertThat(count("SELECT COUNT(*) FROM t_event_outbox WHERE id>? AND status=?", baselineOutboxId,
                OutboxStatus.DEAD_LETTER.name())).isZero();
    }

    @Test
    @DisplayName("手工拒签退运：驱动段联动；终态申请被拒")
    void manualRejectShipmentDrivesSegments_andTerminalRejected() {
        insertOrder("CONFIRMED");
        SegmentDtos.View segPending = createSegment(1, "PENDING");
        SegmentDtos.View segActive = createSegment(2, "IN_TRANSIT");

        ReverseDtos.RequestView req = requestService.create(TENANT, new ReverseDtos.CreateRequest(
                999L, ORDER_ID, "QUALITY", "质量问题", "Q-MAN-" + SUFFIX, BigDecimal.ONE,
                "REQ-MAN-" + SUFFIX));
        requestService.submit(TENANT, req.id());
        requestService.approve(TENANT, req.id(), new ReverseDtos.DecisionRequest(88L, "同意"));
        requestService.dispatch(TENANT, req.id());
        orderService.generate(TENANT, req.id());

        closureService.onReject(TENANT, req.id(), "退关");

        assertThat(status("SELECT segment_status FROM t_order_segment WHERE id=?", segPending.id()))
                .isEqualTo("CANCELLED");
        assertThat(status("SELECT segment_status FROM t_order_segment WHERE id=?", segActive.id()))
                .isEqualTo("EXCEPTION");

        // 终态申请再触发 → STATE_TRANSITION_INVALID
        ReverseDtos.RequestView req2 = requestService.create(TENANT, new ReverseDtos.CreateRequest(
                999L, ORDER_ID, "QUALITY", "质量问题2", "Q-MAN2-" + SUFFIX, BigDecimal.ONE,
                "REQ-MAN2-" + SUFFIX));
        requestService.submit(TENANT, req2.id());
        requestService.reject(TENANT, req2.id(), new ReverseDtos.DecisionRequest(88L, "不符合退货条件"));

        assertThatThrownBy(() -> closureService.onReject(TENANT, req2.id(), "退关"))
                .isInstanceOf(ReverseException.class)
                .extracting(e -> ((ReverseException) e).getErrorCode().getCode())
                .isEqualTo(ReverseErrorCode.STATE_TRANSITION_INVALID.getCode());
    }

    // ------------------------------------------------------------------

    private void awaitLinkage(String requestId) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (System.nanoTime() < deadline) {
            String st = status("SELECT request_status FROM t_return_request WHERE request_id=?", requestId);
            long pending = count("SELECT COUNT(*) FROM t_event_outbox WHERE id>? AND status IN ('PENDING','PROCESSING')",
                    baselineOutboxId);
            if ("EXECUTING".equals(st) && pending == 0) {
                assertThat(count("SELECT COUNT(*) FROM t_event_outbox WHERE id>? AND status=?",
                        baselineOutboxId, OutboxStatus.DEAD_LETTER.name())).isZero();
                return;
            }
            sleep();
        }
        throw new AssertionError("60s 内未完成拒签→退运→段/转运联动, requestId=" + requestId);
    }

    private void awaitOutboxSettled() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
        while (System.nanoTime() < deadline) {
            long pending = count("SELECT COUNT(*) FROM t_event_outbox WHERE id>? AND status IN ('PENDING','PROCESSING')",
                    baselineOutboxId);
            long total = count("SELECT COUNT(*) FROM t_event_outbox WHERE id>?", baselineOutboxId);
            if (total > 0 && pending == 0) return;
            sleep();
        }
        throw new AssertionError("45s 内 outbox 未派发完成");
    }

    private static void sleep() {
        try {
            Thread.sleep(200);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private WmsDeliveryException raiseException(long deliveryId, String type, String desc) {
        RaiseExceptionRequest req = new RaiseExceptionRequest();
        req.setType(type);
        req.setDescription(desc);
        return deliveryOrderService.raiseException(deliveryId, req);
    }

    private SegmentDtos.View createSegment(int no, String targetState) {
        SegmentDtos.View v = segmentService.create(TENANT, new SegmentDtos.CreateRequest(
                ORDER_ID, no, "TRUCK", 11L, 12L, 21L,
                LocalDate.of(2026, 12, 27), LocalDate.of(2026, 12, 28),
                "REQ-SEG-" + no + "-" + SUFFIX, "IT segment " + no));
        if ("IN_TRANSIT".equals(targetState) || "DELIVERED".equals(targetState)) {
            segmentService.advance(TENANT, v.id(), new SegmentDtos.AdvanceRequest("pick", "picked", null));
            segmentService.advance(TENANT, v.id(), new SegmentDtos.AdvanceRequest("depart", "departed", null));
        }
        if ("DELIVERED".equals(targetState)) {
            segmentService.advance(TENANT, v.id(), new SegmentDtos.AdvanceRequest("arrive", "arrived", null));
            segmentService.advance(TENANT, v.id(), new SegmentDtos.AdvanceRequest("deliver", "delivered", null));
        }
        return v;
    }

    /** tasks advances: 0=stay PENDING, 1=ARRIVED, 2=LOADING, 4=DEPARTED. */
    private HandlingDtos.TaskView createTask(int no, int advances) {
        List<SegmentDtos.View> segs = segmentService.listByOrder(TENANT, ORDER_ID);
        HandlingDtos.TaskView t = transshipmentService.create(TENANT, new HandlingDtos.CreateTaskRequest(
                ORDER_ID, segs.get(0).id(), segs.get(segs.size() - 1).id(), 1L, "DIRECT",
                LocalDateTime.now(), "REQ-TS-" + no + "-" + SUFFIX, "IT task " + no));
        if (advances >= 1) {
            transshipmentService.advance(TENANT, t.id(), new HandlingDtos.AdvanceRequest("arrive", "arrive", null));
        }
        if (advances >= 2) {
            transshipmentService.advance(TENANT, t.id(), new HandlingDtos.AdvanceRequest("load", "load", null));
        }
        if (advances >= 3) {
            transshipmentService.advance(TENANT, t.id(), new HandlingDtos.AdvanceRequest("transfer", "transfer", "DOC-" + no));
            transshipmentService.advance(TENANT, t.id(), new HandlingDtos.AdvanceRequest("depart", "depart", null));
        }
        return t;
    }

    private void insertOrder(String orderStatus) {
        cleanup();
        jdbc.update(
                "INSERT INTO t_order (id, tenant_id, order_no, business_type, customer_id, trade_direction, "
                        + " incoterms, service_type, order_status, settlement_currency, total_qty, total_weight_kg, "
                        + " total_volume_cbm, is_dangerous, is_oversized, created_channel, created_at, updated_at, "
                        + " deleted, version) "
                        + "VALUES (?, 1, ?, 'MULTIMODAL', 999, 'EXPORT', 'FOB', 'D2D', ?, 'CNY', "
                        + " 10, 100, 12.5, 0, 0, 'ADMIN', NOW(), NOW(), 0, 1)",
                ORDER_ID, "ORD-REJ-IT-" + SUFFIX, orderStatus);
    }

    private void insertDelivery(long deliveryId, Long freightOrderId, Long customerId, String status) {
        jdbc.update(
                "INSERT INTO wms_delivery_order (id, tenant_id, source_no, source_type, freight_order_id, no, status, "
                        + " warehouse_id, customer_id, total_weight_kg, total_volume_m3, stop_count, sign_required, "
                        + " created_at, updated_at, deleted, version) "
                        + "VALUES (?, 1, ?, 'OUTBOUND', ?, ?, ?, 1, ?, 100, 2, 1, 1, NOW(), NOW(), 0, 1)",
                deliveryId, "OB-REJ-" + deliveryId, freightOrderId, "DO-REJ-" + deliveryId, status, customerId);
    }

    private String status(String sql, Object... args) {
        List<String> rows = jdbc.queryForList(sql, String.class, args);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private long count(String sql, Object... args) {
        Long n = jdbc.queryForObject(sql, Long.class, args);
        return n == null ? 0L : n;
    }

    private void cleanup() {
        jdbc.update("DELETE FROM t_return_inspection WHERE return_order_id IN "
                + "(SELECT id FROM t_return_order WHERE request_ref IN "
                + "(SELECT id FROM t_return_request WHERE order_id=?) OR request_ref IN "
                + "(SELECT id FROM t_return_request WHERE order_id IS NULL AND request_id LIKE 'REJECT-DLV:%'))", ORDER_ID);
        jdbc.update("DELETE FROM t_return_order_item WHERE return_order_id IN "
                + "(SELECT id FROM t_return_order WHERE request_ref IN "
                + "(SELECT id FROM t_return_request WHERE order_id=?) OR request_ref IN "
                + "(SELECT id FROM t_return_request WHERE order_id IS NULL AND request_id LIKE 'REJECT-DLV:%'))", ORDER_ID);
        jdbc.update("DELETE FROM t_return_order WHERE request_ref IN "
                + "(SELECT id FROM t_return_request WHERE order_id=?) OR request_ref IN "
                + "(SELECT id FROM t_return_request WHERE order_id IS NULL AND request_id LIKE 'REJECT-DLV:%')", ORDER_ID);
        jdbc.update("DELETE FROM t_return_request WHERE order_id=? OR (order_id IS NULL AND request_id LIKE 'REJECT-DLV:%')",
                ORDER_ID);
        jdbc.update("DELETE FROM t_handling_order WHERE transshipment_task_id IN "
                + "(SELECT id FROM t_transshipment_task WHERE order_id=?)", ORDER_ID);
        jdbc.update("DELETE FROM t_transshipment_task WHERE order_id=?", ORDER_ID);
        jdbc.update("DELETE FROM t_segment_handover WHERE order_id=?", ORDER_ID);
        jdbc.update("DELETE FROM t_order_segment WHERE order_id=?", ORDER_ID);
        jdbc.update("DELETE FROM t_sla_event WHERE exception_id IN "
                + "(SELECT id FROM wms_delivery_exception WHERE order_id BETWEEN ? AND ?)", DELIVERY_ID_1, DELIVERY_ID_3);
        jdbc.update("DELETE FROM wms_delivery_exception WHERE order_id BETWEEN ? AND ?", DELIVERY_ID_1, DELIVERY_ID_3);
        jdbc.update("DELETE FROM wms_delivery_order WHERE id BETWEEN ? AND ?", DELIVERY_ID_1, DELIVERY_ID_3);
        jdbc.update("DELETE FROM t_order WHERE id=?", ORDER_ID);
    }
}
