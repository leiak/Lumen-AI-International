package com.lumen.integration;

import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.OutboxStatus;
import com.lumen.finance.dto.PayableDtos;
import com.lumen.finance.service.PayableService;
import com.lumen.procurement.dto.ProcurementDtos;
import com.lumen.procurement.service.PayablePort;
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
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 迭代 4.43 — 采购收货 → 财务应付 + WMS 入库草稿 真实端口接线端到端 IT.
 *
 * <p>锁：
 * <ul>
 *   <li>真实适配器覆盖日志桩（{@code @Primary}）：全量到货后自动生成 OPEN 应付单与 DRAFT 入库单；</li>
 *   <li>WMS 入库草稿按 sku 映射货品行、显式 {@code source_po_id}、单号 {@code PI-{poId}}；</li>
 *   <li>幂等：重复 {@code PayablePort.accrue} 不重复建单/不重发 {@code ap.created}；</li>
 *   <li>ap.created/ap.approved/ap.paid/ap.cancelled 经真实 outbox 派发全 DONE、无死信。</li>
 * </ul>
 */
@DisplayName("Payable + WMS 采购入库接线 IT (4.43)")
@TestPropertySource(properties = "lumen.outbox.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PayableWmsWiringIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final String SUFFIX = UUID.randomUUID().toString().substring(0, 8);
    private static final List<String> AP_EVENTS =
            List.of("ap.created", "ap.approved", "ap.paid", "ap.cancelled");

    @Autowired private JdbcTemplate jdbc;
    @Autowired private PurchaseSupplierService supplierService;
    @Autowired private PurchaseContractService contractService;
    @Autowired private PurchaseRequestService requestService;
    @Autowired private PurchaseOrderService orderService;
    @Autowired private PayableService payableService;
    @Autowired private PayablePort payablePort;

    @BeforeEach
    void setUp() {
        TenantContext.set(TENANT);
        clean();
    }

    @AfterEach
    void tearDown() {
        clean();
        TenantContext.clear();
    }

    @Test
    @DisplayName("全量到货 → OPEN 应付 + DRAFT 入库（source_po_id/行映射/幂等）→ approve/pay → ap.* 全 DONE")
    void receipt_wiresPayableAndWmsInbound() {
        String sku = seedWms();
        ProcurementDtos.SupplierView supplier = createSupplier("A");
        ProcurementDtos.ContractView contract = createActiveContract(supplier.id());
        ProcurementDtos.OrderView po = createConfirmedPo(supplier.id(), contract.id(), "FLOW", sku, "5", "20");

        ProcurementDtos.OrderView received = orderService.receive(TENANT, po.id(),
                new ProcurementDtos.ReceiveRequest(88L, "全量到货",
                        List.of(new ProcurementDtos.ReceiveLine(sku, new BigDecimal("5"), "QUALIFIED", "ok"))));
        assertThat(received.poStatus()).isEqualTo("RECEIVED");
        assertThat(received.orderAmount()).isEqualByComparingTo("100");

        // 1) 财务应付：OPEN + AP 编号 + 金额/供应商/币种
        Map<String, Object> payable = jdbc.queryForMap(
                "SELECT id, payable_no, po_id, supplier_id, amount, currency_code, status "
                        + "FROM t_payable WHERE tenant_id=? AND po_id=?", TENANT, po.id());
        assertThat(payable.get("status")).isEqualTo("OPEN");
        assertThat((String) payable.get("payable_no")).startsWith("AP");
        assertThat(((Number) payable.get("supplier_id")).longValue()).isEqualTo(supplier.id());
        assertThat(new BigDecimal(payable.get("amount").toString())).isEqualByComparingTo("100");
        assertThat(payable.get("currency_code")).isEqualTo("CNY");
        Long payableId = ((Number) payable.get("id")).longValue();

        // 2) WMS 采购入库草稿：PI-{poId} + source_po_id + 有效 ACTIVE 仓库 + 行映射到 wms_item
        Map<String, Object> note = jdbc.queryForMap(
                "SELECT id, no, warehouse_id, customer_id, status, source_po_id, remark "
                        + "FROM wms_inbound_note WHERE tenant_id=? AND source_po_id=?", TENANT, po.id());
        assertThat(note.get("no")).isEqualTo("PI-" + po.id());
        assertThat(note.get("status")).isEqualTo("DRAFT");
        assertThat(((Number) note.get("source_po_id")).longValue()).isEqualTo(po.id());
        Long warehouseId = ((Number) note.get("warehouse_id")).longValue();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM wms_warehouse WHERE tenant_id=? AND id=? AND status='ACTIVE'",
                Integer.class, TENANT, warehouseId)).isEqualTo(1);
        assertThat(String.valueOf(note.get("remark"))).contains(po.poNo());

        Long noteId = ((Number) note.get("id")).longValue();
        List<Map<String, Object>> lines = jdbc.queryForList(
                "SELECT item_id, qty FROM wms_inbound_line WHERE note_id=? AND deleted=0", noteId);
        assertThat(lines).hasSize(1);
        Long wmsItemId = jdbc.queryForObject(
                "SELECT id FROM wms_item WHERE tenant_id=? AND sku=?", Long.class, TENANT, sku);
        assertThat(((Number) lines.get(0).get("item_id")).longValue()).isEqualTo(wmsItemId);
        assertThat(new BigDecimal(lines.get(0).get("qty").toString())).isEqualByComparingTo("5");

        // 3) 幂等：重复 accrue 不新增应付单、不新增入库单、不重发 ap.created
        payablePort.accrue(TENANT, po.id(), received.orderAmount(), "CNY");
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_payable WHERE tenant_id=? AND po_id=?", Integer.class, TENANT, po.id()))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM wms_inbound_note WHERE tenant_id=? AND source_po_id=?", Integer.class, TENANT, po.id()))
                .isEqualTo(1);

        // 4) 状态推进 + outbox 派发
        assertThat(payableService.approve(TENANT, payableId, 9L).status()).isEqualTo("APPROVED");
        assertThat(payableService.pay(TENANT, payableId, 9L).status()).isEqualTo("PAID");
        awaitEventsDone(payableId, List.of("ap.created", "ap.approved", "ap.paid"));

        Integer createdCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_event_outbox WHERE event_type='ap.created' AND aggregate_id=?",
                Integer.class, String.valueOf(payableId));
        assertThat(createdCount).as("幂等 accrue 不应重发 ap.created").isEqualTo(1);
        Integer dead = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_event_outbox WHERE event_type LIKE 'ap.%' AND status=?",
                Integer.class, OutboxStatus.DEAD_LETTER.name());
        assertThat(dead).as("应付事件不允许死信").isZero();
    }

    @Test
    @DisplayName("取消路径：OPEN → CANCELLED 记原因，ap.cancelled 经 outbox 派发 DONE")
    void cancelFlow_publishesCancelled() {
        String sku = seedWms();
        ProcurementDtos.SupplierView supplier = createSupplier("B");
        ProcurementDtos.ContractView contract = createActiveContract(supplier.id());
        ProcurementDtos.OrderView po = createConfirmedPo(supplier.id(), contract.id(), "CANCEL", sku, "2", "30");

        orderService.receive(TENANT, po.id(),
                new ProcurementDtos.ReceiveRequest(88L, "全量到货",
                        List.of(new ProcurementDtos.ReceiveLine(sku, new BigDecimal("2"), "QUALIFIED", "ok"))));

        Map<String, Object> payableRow = jdbc.queryForMap(
                "SELECT id, status FROM t_payable WHERE tenant_id=? AND po_id=?", TENANT, po.id());
        Long payableId = ((Number) payableRow.get("id")).longValue();
        assertThat(payableRow.get("status")).isEqualTo("OPEN");

        PayableDtos.View cancelled = payableService.cancel(TENANT, payableId, "供应商取消订单", 9L);
        assertThat(cancelled.status()).isEqualTo("CANCELLED");
        assertThat(cancelled.cancelReason()).isEqualTo("供应商取消订单");

        awaitEventsDone(payableId, List.of("ap.created", "ap.cancelled"));
        List<PayableDtos.View> cancelledList = payableService.list(TENANT, "CANCELLED", supplier.id());
        assertThat(cancelledList).extracting(PayableDtos.View::id).contains(payableId);
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private String seedWms() {
        String sku = "SKU-PW-" + SUFFIX + "-" + System.nanoTime();
        jdbc.update("INSERT INTO wms_warehouse (tenant_id, code, name, type, status, created_at, updated_at, deleted, version) "
                + "VALUES (?, ?, 'PW测试仓', 'SELF', 'ACTIVE', NOW(), NOW(), 0, 1)", TENANT, "WH-PW-" + SUFFIX);
        jdbc.update("INSERT INTO wms_item (tenant_id, sku, name, uom, unit_cost, created_at, updated_at, deleted, version) "
                + "VALUES (?, ?, 'PW测试货品', 'PCS', 10.0000, NOW(), NOW(), 0, 1)", TENANT, sku);
        return sku;
    }

    private ProcurementDtos.SupplierView createSupplier(String tag) {
        return supplierService.create(TENANT, new ProcurementDtos.CreateSupplierRequest(
                "SUP-PW-" + tag + "-" + SUFFIX, "4.43 测试供应商", "张三", "13800000000",
                "pw@example.com", "MATERIAL", "NET30", "IT"));
    }

    private ProcurementDtos.ContractView createActiveContract(Long supplierId) {
        ProcurementDtos.ContractView c = contractService.create(TENANT,
                new ProcurementDtos.CreateContractRequest(supplierId, BigDecimal.valueOf(10000), "CNY",
                        LocalDate.now(), LocalDate.now().plusDays(30), "4.43 IT"));
        return contractService.activate(TENANT, c.id());
    }

    private ProcurementDtos.OrderView createConfirmedPo(Long supplierId, Long contractId,
                                                       String tag, String sku, String qty, String unitPrice) {
        ProcurementDtos.RequestView pr = requestService.create(TENANT,
                new ProcurementDtos.CreateRequestRequest(
                        "REQ-PW-" + tag + "-" + SUFFIX, 88L, "MATERIAL", BigDecimal.valueOf(1000), "CNY", "IT",
                        List.of(new ProcurementDtos.RequestItemRequest(sku, "PW 测试货品",
                                new BigDecimal(qty), new BigDecimal(unitPrice), "PCS"))));
        requestService.submit(TENANT, pr.id());
        requestService.approve(TENANT, pr.id(), new ProcurementDtos.DecisionRequest(88L, "MANAGER", "同意"));
        ProcurementDtos.OrderView po = orderService.createFromRequest(TENANT, pr.id(),
                new ProcurementDtos.ConvertRequest(supplierId, contractId, LocalDate.now().plusDays(7), "IT"));
        orderService.submit(TENANT, po.id());
        return orderService.confirm(TENANT, po.id());
    }

    private void awaitEventsDone(Long payableId, List<String> types) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
        String placeholders = String.join(",", types.stream().map(t -> "?").toList());
        while (System.nanoTime() < deadline) {
            Object[] args = new Object[types.size() + 1];
            args[0] = String.valueOf(payableId);
            for (int i = 0; i < types.size(); i++) {
                args[i + 1] = types.get(i);
            }
            List<String> statuses = jdbc.queryForList(
                    "SELECT status FROM t_event_outbox WHERE aggregate_id=? AND event_type IN (" + placeholders + ")",
                    String.class, args);
            if (statuses.size() >= types.size() && statuses.stream().allMatch(s ->
                    OutboxStatus.DONE.name().equals(s) || OutboxStatus.DEAD_LETTER.name().equals(s))) {
                assertThat(statuses).as("ap 事件不能进死信").allMatch(s -> OutboxStatus.DONE.name().equals(s));
                return;
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
        throw new AssertionError("ap 事件 outbox 45s 内未派发完成：payableId=" + payableId + " types=" + types);
    }

    private void clean() {
        String likeReq = "REQ-PW-%-" + SUFFIX;
        String prIds = "SELECT id FROM t_purchase_request WHERE request_id LIKE ?";
        String poOfReq = "SELECT id FROM t_purchase_order WHERE pr_id IN (" + prIds + ")";
        jdbc.update("DELETE FROM t_event_outbox WHERE event_type LIKE 'ap.%' AND aggregate_id IN "
                + "(SELECT CAST(id AS CHAR) FROM t_payable WHERE po_id IN (" + poOfReq + "))", likeReq);
        jdbc.update("DELETE FROM wms_inbound_line WHERE note_id IN (SELECT id FROM wms_inbound_note "
                + "WHERE source_po_id IN (" + poOfReq + "))", likeReq);
        jdbc.update("DELETE FROM wms_inbound_note WHERE source_po_id IN (" + poOfReq + ")", likeReq);
        jdbc.update("DELETE FROM t_payable WHERE po_id IN (" + poOfReq + ")", likeReq);
        jdbc.update("DELETE FROM t_purchase_order_item WHERE po_id IN "
                + "(SELECT id FROM t_purchase_order WHERE pr_id IN (" + prIds + "))", likeReq);
        jdbc.update("DELETE FROM t_purchase_order WHERE pr_id IN (" + prIds + ")", likeReq);
        jdbc.update("DELETE FROM t_purchase_request_item WHERE pr_id IN (" + prIds + ")", likeReq);
        jdbc.update("DELETE FROM t_purchase_request WHERE request_id LIKE ?", likeReq);
        jdbc.update("DELETE FROM t_purchase_contract WHERE supplier_id IN "
                + "(SELECT id FROM t_purchase_supplier WHERE supplier_no LIKE ?)", "SUP-PW-%-" + SUFFIX);
        jdbc.update("DELETE FROM t_purchase_supplier WHERE supplier_no LIKE ?", "SUP-PW-%-" + SUFFIX);
        jdbc.update("DELETE FROM wms_item WHERE sku LIKE ?", "SKU-PW-" + SUFFIX + "%");
        jdbc.update("DELETE FROM wms_warehouse WHERE code LIKE ?", "WH-PW-" + SUFFIX + "%");
    }
}
