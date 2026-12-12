package com.lumen.integration;

import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.OutboxStatus;
import com.lumen.procurement.dto.ProcurementDtos;
import com.lumen.procurement.service.PurchaseContractService;
import com.lumen.procurement.service.PurchaseOrderService;
import com.lumen.procurement.service.PurchaseRequestService;
import com.lumen.procurement.service.PurchaseSupplierService;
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
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** 4.20-T7: 采购供应全链路事件经真实 outbox 派发，11 类 pu/po 事件全到位、无死信、不改订单. */
@DisplayName("ProcurementOutbox IT")
@TestPropertySource(properties = "lumen.outbox.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ProcurementOutboxIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final long ORDER_ID = 7712L;
    private static final String SUFFIX = UUID.randomUUID().toString().substring(0, 8);

    private static final List<String> EVENT_TYPES = List.of(
            "pu.requested", "pu.approved", "pu.rejected", "pu.converted",
            "po.created", "po.submitted", "po.confirmed", "po.cancelled",
            "po.partial", "po.received", "po.closed");

    @Autowired private JdbcTemplate jdbc;
    @Autowired private PurchaseSupplierService supplierService;
    @Autowired private PurchaseContractService contractService;
    @Autowired private PurchaseRequestService requestService;
    @Autowired private PurchaseOrderService orderService;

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
                ORDER_ID, "ORD-PROC-IT-" + SUFFIX);
    }

    @AfterEach
    void tearDown() {
        clean();
        TenantContext.clear();
    }

    @Test
    @DisplayName("供应商→合同→PR 审批→转单→确认→部分/全部收货→关单 + 驳回 + 取消：11 事件全 DONE")
    void procurementEvents_dispatchWithoutDeadLetter() {
        String orderStatusBefore = anyStatus("SELECT order_status FROM t_order WHERE id=?", ORDER_ID);
        String orderNoBefore = anyStatus("SELECT order_no FROM t_order WHERE id=?", ORDER_ID);

        ProcurementDtos.SupplierView supplier = supplierService.create(TENANT,
                new ProcurementDtos.CreateSupplierRequest("SUP-" + SUFFIX, "包装材料供应商",
                        "张三", "13800000000", "sup@example.com", "PACKAGING", "NET30", "IT"));
        ProcurementDtos.ContractView contract = contractService.create(TENANT,
                new ProcurementDtos.CreateContractRequest(supplier.id(), BigDecimal.valueOf(10000),
                        "CNY", LocalDate.now(), LocalDate.now().plusDays(30), "年度框架"));
        assertThat(contractService.activate(TENANT, contract.id()).status()).isEqualTo("ACTIVE");

        // 1) 正向闭环：requested/approved/converted/created/submitted/confirmed/partial/received/closed
        ProcurementDtos.RequestView pr1 = request("FLOW", "PACKAGING", "纸箱");
        requestService.submit(TENANT, pr1.id());
        assertThat(requestService.approve(TENANT, pr1.id(),
                new ProcurementDtos.DecisionRequest(88L, "MANAGER", "同意")).requestStatus())
                .isEqualTo("APPROVED");
        ProcurementDtos.OrderView po1 = orderService.createFromRequest(TENANT, pr1.id(),
                new ProcurementDtos.ConvertRequest(supplier.id(), contract.id(),
                        LocalDate.now().plusDays(7), "IT"));
        orderService.submit(TENANT, po1.id());
        orderService.confirm(TENANT, po1.id());
        assertThat(orderService.receive(TENANT, po1.id(),
                new ProcurementDtos.ReceiveRequest(88L, "首批",
                        List.of(new ProcurementDtos.ReceiveLine("SKU-纸箱", BigDecimal.valueOf(4),
                                "QUALIFIED", "ok")))).poStatus()).isEqualTo("PARTIAL_RECEIVED");
        assertThat(orderService.receive(TENANT, po1.id(),
                new ProcurementDtos.ReceiveRequest(88L, "补齐",
                        List.of(new ProcurementDtos.ReceiveLine("SKU-纸箱", BigDecimal.valueOf(6),
                                "QUALIFIED", "ok")))).poStatus()).isEqualTo("RECEIVED");
        assertThat(orderService.close(TENANT, po1.id()).poStatus()).isEqualTo("CLOSED");

        // 2) 驳回：requested/rejected
        ProcurementDtos.RequestView pr2 = request("REJECT", "MATERIAL", "耗材");
        requestService.submit(TENANT, pr2.id());
        assertThat(requestService.reject(TENANT, pr2.id(),
                new ProcurementDtos.DecisionRequest(88L, null, "预算不足")).requestStatus())
                .isEqualTo("REJECTED");

        // 3) 取消：requested/approved/converted/created/submitted/cancelled
        ProcurementDtos.RequestView pr3 = request("CANCEL", "SERVICE", "代理服务");
        requestService.submit(TENANT, pr3.id());
        requestService.approve(TENANT, pr3.id(),
                new ProcurementDtos.DecisionRequest(88L, "MANAGER", "同意"));
        ProcurementDtos.OrderView po3 = orderService.createFromRequest(TENANT, pr3.id(),
                new ProcurementDtos.ConvertRequest(supplier.id(), contract.id(), null, "IT"));
        orderService.submit(TENANT, po3.id());
        assertThat(orderService.cancel(TENANT, po3.id(),
                new ProcurementDtos.CancelRequest("供应商拒单")).poStatus()).isEqualTo("CANCELLED");

        awaitOutboxDone();

        for (String type : EVENT_TYPES) {
            Integer count = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM t_event_outbox WHERE event_type=?", Integer.class, type);
            assertThat(count).as("事件键 %s 必须至少写一条 outbox", type).isGreaterThan(0);
        }
        Integer dead = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_event_outbox WHERE (event_type LIKE 'pu.%' OR event_type LIKE 'po.%') "
                        + "AND status=?", Integer.class, OutboxStatus.DEAD_LETTER.name());
        assertThat(dead).as("采购事件不允许死信").isZero();

        assertThat(anyStatus("SELECT order_status FROM t_order WHERE id=?", ORDER_ID)).isEqualTo(orderStatusBefore);
        assertThat(anyStatus("SELECT order_no FROM t_order WHERE id=?", ORDER_ID)).isEqualTo(orderNoBefore);

        assertThat(anyStatus("SELECT po_status FROM t_purchase_order WHERE id=?", po1.id())).isEqualTo("CLOSED");
        assertThat(anyStatus("SELECT po_status FROM t_purchase_order WHERE id=?", po3.id())).isEqualTo("CANCELLED");
        assertThat(anyStatus("SELECT request_status FROM t_purchase_request WHERE id=?", pr2.id())).isEqualTo("REJECTED");
        assertThat(jdbc.queryForObject(
                "SELECT received_qty FROM t_purchase_order_item WHERE po_id=?", BigDecimal.class, po1.id()))
                .isEqualByComparingTo("10");
    }

    private ProcurementDtos.RequestView request(String tag, String reqType, String itemName) {
        return requestService.create(TENANT, new ProcurementDtos.CreateRequestRequest(
                "REQ-PU-" + tag + "-" + SUFFIX, 88L, reqType, BigDecimal.valueOf(1000), "CNY", "IT",
                List.of(new ProcurementDtos.RequestItemRequest("SKU-" + itemName, itemName,
                        BigDecimal.TEN, BigDecimal.valueOf(20), "PCS"))));
    }

    private void awaitOutboxDone() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
        String placeholders = String.join(",", EVENT_TYPES.stream().map(t -> "?").toList());
        while (System.nanoTime() < deadline) {
            List<String> statuses = jdbc.queryForList(
                    "SELECT status FROM t_event_outbox WHERE event_type IN (" + placeholders + ")",
                    String.class, EVENT_TYPES.toArray());
            if (statuses.size() >= 11 && statuses.stream().allMatch(s ->
                    OutboxStatus.DONE.name().equals(s) || OutboxStatus.DEAD_LETTER.name().equals(s))) {
                assertThat(statuses).as("采购域事件不能进死信")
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
        throw new AssertionError("pu/po 事件 outbox 45s 内未派发完成");
    }

    private String anyStatus(String sql, Object... args) {
        List<String> rows = jdbc.queryForList(sql, String.class, args);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private void clean() {
        String placeholders = String.join(",", EVENT_TYPES.stream().map(t -> "?").toList());
        jdbc.update("DELETE FROM t_event_outbox WHERE event_type IN (" + placeholders + ")",
                EVENT_TYPES.toArray());
        String prIds = "SELECT id FROM t_purchase_request WHERE request_id LIKE ?";
        jdbc.update("DELETE FROM t_purchase_order_item WHERE po_id IN "
                + "(SELECT id FROM t_purchase_order WHERE pr_id IN (" + prIds + "))", "%" + SUFFIX);
        jdbc.update("DELETE FROM t_purchase_order WHERE pr_id IN (" + prIds + ")", "%" + SUFFIX);
        jdbc.update("DELETE FROM t_purchase_request_item WHERE pr_id IN (" + prIds + ")", "%" + SUFFIX);
        jdbc.update("DELETE FROM t_purchase_request WHERE request_id LIKE ?", "%" + SUFFIX);
        jdbc.update("DELETE FROM t_purchase_contract WHERE supplier_id IN "
                + "(SELECT id FROM t_purchase_supplier WHERE supplier_no LIKE ?)", "%" + SUFFIX);
        jdbc.update("DELETE FROM t_purchase_supplier WHERE supplier_no LIKE ?", "%" + SUFFIX);
        jdbc.update("DELETE FROM t_order WHERE id=?", ORDER_ID);
    }
}
