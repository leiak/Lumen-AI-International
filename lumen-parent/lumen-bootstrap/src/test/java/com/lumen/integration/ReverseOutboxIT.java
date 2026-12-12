package com.lumen.integration;

import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.OutboxStatus;
import com.lumen.reverse.dto.ReverseDtos;
import com.lumen.reverse.service.ReturnClosureService;
import com.lumen.reverse.service.ReturnOrderService;
import com.lumen.reverse.service.ReturnRequestService;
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
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** 4.19-T7: 逆向物流全链路事件经真实 outbox 派发，12 类 rv.* 全到位、无死信、不改委托单. */
@DisplayName("ReverseOutbox IT")
@TestPropertySource(properties = "lumen.outbox.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ReverseOutboxIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final long ORDER_ID = 7711L;
    private static final String SUFFIX = UUID.randomUUID().toString().substring(0, 8);

    private static final List<String> RV_EVENT_TYPES = List.of(
            "rv.requested", "rv.approved", "rv.rejected", "rv.executing",
            "rv.received", "rv.inspecting", "rv.processed",
            "rv.restock", "rv.repair", "rv.scrap",
            "rv.refunded", "rv.closed");

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ReturnRequestService requestService;
    @Autowired private ReturnOrderService orderService;
    @Autowired private ReturnClosureService closureService;

    @BeforeEach
    void setUp() {
        TenantContext.set(TENANT);
        clean();
        jdbc.update(
                "INSERT INTO t_order (id, tenant_id, order_no, business_type, customer_id, trade_direction, "
                        + " incoterms, service_type, order_status, settlement_currency, total_qty, total_weight_kg, "
                        + " total_volume_cbm, is_dangerous, is_oversized, created_channel, created_at, updated_at, "
                        + " deleted, version) "
                        + "VALUES (?, 1, ?, 'EXPORT', 999, 'EXPORT', 'FOB', 'D2D', 'CONFIRMED', 'CNY', "
                        + " 10, 100, 12.5, 0, 0, 'ADMIN', NOW(), NOW(), 0, 1)",
                ORDER_ID, "ORD-REVERSE-IT-" + SUFFIX);
    }

    @AfterEach
    void tearDown() {
        clean();
        TenantContext.clear();
    }

    @Test
    @DisplayName("申请→审批→下发→收货→质检→处置(退库/维修/报废)→退费→关单 + 驳回：outbox 全 DONE，委托单零改动")
    void reverseEvents_dispatchWithoutDeadLetter() {
        String orderStatusBefore = anyStatus("SELECT order_status FROM t_order WHERE id=?", ORDER_ID);
        String orderNoBefore = anyStatus("SELECT order_no FROM t_order WHERE id=?", ORDER_ID);

        // 1) 退库闭环：覆盖 rv.requested/approved/executing/received/inspecting/restock/processed/refunded/closed
        fullFlow("RESTOCK", "QUALITY", "SELLABLE");
        // 2) 维修翻新：rv.repair
        fullFlow("REPAIR", "WRONG_SHIP", "REPAIRABLE");
        // 3) 报废：rv.scrap
        fullFlow("SCRAP", "QUALITY", "SCRAP");

        // 4) 驳回关单：rv.rejected + 第二条 rv.closed
        ReverseDtos.RequestView rejected = request("REJECT", "EXCHANGE");
        requestService.submit(TENANT, rejected.id());
        requestService.reject(TENANT, rejected.id(), new ReverseDtos.DecisionRequest(88L, "不符合退货条件"));
        assertThat(closureService.close(TENANT, rejected.id()).requestStatus()).isEqualTo("CLOSED");

        awaitOutboxDone();

        // 12 个键全部真实派发过 —— 漏注册任何一个都会在 outbox 卡死/死信，这里直接抓到
        for (String type : RV_EVENT_TYPES) {
            Integer count = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM t_event_outbox WHERE event_type=?", Integer.class, type);
            assertThat(count).as("事件键 %s 必须至少写了一条 outbox", type).isGreaterThan(0);
        }
        Integer dead = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_event_outbox WHERE event_type LIKE 'rv.%' AND status=?",
                Integer.class, OutboxStatus.DEAD_LETTER.name());
        assertThat(dead).as("rv.* 事件不允许死信").isZero();

        assertThat(anyStatus("SELECT order_status FROM t_order WHERE id=?", ORDER_ID)).isEqualTo(orderStatusBefore);
        assertThat(anyStatus("SELECT order_no FROM t_order WHERE id=?", ORDER_ID)).isEqualTo(orderNoBefore);
        assertThat(anyStatus("SELECT request_status FROM t_return_request WHERE request_id=?",
                "REQ-RV-RESTOCK-" + SUFFIX)).isEqualTo("CLOSED");
        assertThat(anyStatus("SELECT return_order_status FROM t_return_order WHERE request_ref = "
                + "(SELECT id FROM t_return_request WHERE request_id=?)",
                "REQ-RV-RESTOCK-" + SUFFIX)).isEqualTo("CLOSED");
    }

    /** 一条完整正向流程，result 决定处置分支事件. */
    private void fullFlow(String tag, String returnType, String result) {
        ReverseDtos.RequestView request = request(tag, returnType);
        requestService.submit(TENANT, request.id());
        assertThat(requestService.approve(TENANT, request.id(),
                new ReverseDtos.DecisionRequest(88L, "质量审核通过")).requestStatus()).isEqualTo("APPROVED");
        requestService.dispatch(TENANT, request.id());
        ReverseDtos.OrderView order = orderService.generate(TENANT, request.id());
        orderService.receive(TENANT, order.id(), new ReverseDtos.ReceiveRequest(List.of(
                new ReverseDtos.ReceiveItem("SKU-" + tag, BigDecimal.TEN, "B-" + SUFFIX))));
        requestService.markReceived(TENANT, request.id());
        orderService.inspect(TENANT, order.id(), 88L);
        requestService.markInspecting(TENANT, request.id());
        orderService.dispose(TENANT, order.id(),
                new ReverseDtos.DisposeRequest(88L, result, null, "verified", null));
        requestService.markProcessed(TENANT, request.id());
        closureService.refund(TENANT, request.id(), BigDecimal.valueOf(5));
        assertThat(closureService.close(TENANT, request.id()).requestStatus()).isEqualTo("CLOSED");
        assertThat(orderService.close(TENANT, order.id()).returnOrderStatus()).isEqualTo("CLOSED");
    }

    private ReverseDtos.RequestView request(String tag, String returnType) {
        return requestService.create(TENANT, new ReverseDtos.CreateRequest(999L, ORDER_ID,
                returnType, "货物质量问题", "Q-" + tag + "-" + SUFFIX,
                BigDecimal.TEN, "REQ-RV-" + tag + "-" + SUFFIX));
    }

    private void awaitOutboxDone() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
        String placeholders = String.join(",", RV_EVENT_TYPES.stream().map(t -> "?").toList());
        while (System.nanoTime() < deadline) {
            List<String> statuses = jdbc.queryForList(
                    "SELECT status FROM t_event_outbox WHERE event_type IN (" + placeholders + ")",
                    String.class, RV_EVENT_TYPES.toArray());
            if (statuses.size() >= 12 && statuses.stream().allMatch(s ->
                    OutboxStatus.DONE.name().equals(s) || OutboxStatus.DEAD_LETTER.name().equals(s))) {
                assertThat(statuses).as("逆向物流域事件不能进死信")
                        .allMatch(s -> OutboxStatus.DONE.name().equals(s));
                return;
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
        throw new AssertionError("rv.* 事件 outbox 45s 内未派发完成");
    }

    private String anyStatus(String sql, Object... args) {
        List<String> rows = jdbc.queryForList(sql, String.class, args);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private void clean() {
        String placeholders = String.join(",", RV_EVENT_TYPES.stream().map(t -> "?").toList());
        jdbc.update("DELETE FROM t_event_outbox WHERE event_type IN (" + placeholders + ")",
                RV_EVENT_TYPES.toArray());
        jdbc.update("DELETE FROM t_return_inspection WHERE return_order_id IN "
                + "(SELECT id FROM t_return_order WHERE request_ref IN "
                + "(SELECT id FROM t_return_request WHERE order_id=?))", ORDER_ID);
        jdbc.update("DELETE FROM t_return_order_item WHERE return_order_id IN "
                + "(SELECT id FROM t_return_order WHERE request_ref IN "
                + "(SELECT id FROM t_return_request WHERE order_id=?))", ORDER_ID);
        jdbc.update("DELETE FROM t_return_order WHERE request_ref IN "
                + "(SELECT id FROM t_return_request WHERE order_id=?)", ORDER_ID);
        jdbc.update("DELETE FROM t_return_request WHERE order_id=?", ORDER_ID);
        jdbc.update("DELETE FROM t_order WHERE id=?", ORDER_ID);
    }
}
