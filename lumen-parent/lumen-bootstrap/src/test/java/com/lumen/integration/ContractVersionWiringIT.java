package com.lumen.integration;

import com.lumen.common.tenant.TenantContext;
import com.lumen.procurement.ProcurementErrorCode;
import com.lumen.procurement.ProcurementException;
import com.lumen.procurement.dto.ContractVersionDtos;
import com.lumen.procurement.dto.ProcurementDtos;
import com.lumen.procurement.service.ContractVersionService;
import com.lumen.procurement.service.PurchaseOrderService;
import com.lumen.procurement.service.PurchaseRequestService;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 4.51 合同版本与电子签端到端：init → 双签 → 生效 → PR→PO 转单 + 变更替代 + 摘要防篡改. */
@DisplayName("ContractVersion Wiring IT (4.51)")
@TestPropertySource(properties = "lumen.outbox.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ContractVersionWiringIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final long SUPPLIER = 9L;
    private static final String SUFFIX = UUID.randomUUID().toString().substring(0, 8);

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ContractVersionService versionService;
    @Autowired private PurchaseRequestService requestService;
    @Autowired private PurchaseOrderService orderService;

    @BeforeEach
    void setUp() {
        TenantContext.set(TENANT);
        clean();
        jdbc.update("INSERT IGNORE INTO t_purchase_supplier (id,tenant_id,supplier_no,name,supplier_status,version,deleted) "
                + "VALUES (?,1,'SUP-CV-TEST','合同签署测试供应商','ACTIVE',0,0)", SUPPLIER);
    }

    @AfterEach
    void tearDown() {
        clean();
        TenantContext.clear();
    }

    @Test
    @DisplayName("全流程：init → submit → 双签 → activate → PR→PO 转单 → amend 替代旧版")
    void fullLifecycle() {
        Long contractId = versionService.init(TENANT, initReq("100.0000", "条款A"), 42L).contractId();
        Long v1 = versionService.list(TENANT, contractId, null).get(0).id();

        assertThat(versionService.submit(TENANT, v1, 42L).status()).isEqualTo("SIGNING");
        String digest = versionService.digest(TENANT, v1).digest();
        assertThat(digest).hasSize(64);

        // 摘要不符拒签
        assertThatThrownBy(() -> versionService.sign(TENANT, v1,
                new ContractVersionDtos.SignRequest("BUYER", "采购甲", "ESIGN-1", "bad"), 42L))
                .isInstanceOf(ProcurementException.class)
                .extracting("errorCode").isEqualTo(ProcurementErrorCode.CONTRACT_SIGNATURE_INVALID);

        assertThat(versionService.sign(TENANT, v1,
                new ContractVersionDtos.SignRequest("BUYER", "采购甲", "ESIGN-1", digest), 42L)
                .status()).isEqualTo("SIGNING");
        // 同角色幂等
        assertThat(versionService.sign(TENANT, v1,
                new ContractVersionDtos.SignRequest("BUYER", "采购甲", "ESIGN-1", digest), 42L)
                .signatureCount()).isEqualTo(1);
        assertThat(versionService.sign(TENANT, v1,
                new ContractVersionDtos.SignRequest("SUPPLIER", "供应商乙", "ESIGN-2", digest), 42L)
                .status()).isEqualTo("SIGNED");
        assertThat(versionService.signatures(TENANT, v1)).hasSize(2);

        assertThat(versionService.activate(TENANT, v1, 42L).status()).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT contract_status FROM t_purchase_contract WHERE id=?",
                String.class, contractId)).isEqualTo("ACTIVE");

        // PR→PO 转单：已签版本合同放行
        Long requestId = seedApprovedRequest();
        orderService.createFromRequest(TENANT, requestId,
                new ProcurementDtos.ConvertRequest(SUPPLIER, contractId, LocalDate.now().plusDays(5), "4.51 验收"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_purchase_order WHERE tenant_id=? AND pr_id=?",
                Integer.class, TENANT, requestId)).isEqualTo(1);

        // 变更生成 v2 → 双签 → 生效，v1 自动 SUPERSEDED 且主表金额同步
        ContractVersionDtos.View v2 = versionService.amend(TENANT, contractId,
                new ContractVersionDtos.AmendRequest(new BigDecimal("120.0000"), "CNY",
                        LocalDate.now().minusDays(1), LocalDate.now().plusDays(30), "条款B", "调价"), 42L);
        assertThat(v2.versionNo()).isEqualTo(2);
        assertThat(v2.status()).isEqualTo("DRAFT");
        assertThat(versionService.submit(TENANT, v2.id(), 42L).status()).isEqualTo("SIGNING");
        String d2 = versionService.digest(TENANT, v2.id()).digest();
        versionService.sign(TENANT, v2.id(),
                new ContractVersionDtos.SignRequest("BUYER", "采购甲", "ESIGN-3", d2), 42L);
        versionService.sign(TENANT, v2.id(),
                new ContractVersionDtos.SignRequest("SUPPLIER", "供应商乙", "ESIGN-4", d2), 42L);
        assertThat(versionService.activate(TENANT, v2.id(), 42L).status()).isEqualTo("ACTIVE");

        assertThat(versionService.get(TENANT, v1).status()).isEqualTo("SUPERSEDED");
        assertThat(jdbc.queryForObject("SELECT contract_amount FROM t_purchase_contract WHERE id=?",
                BigDecimal.class, contractId)).isEqualByComparingTo("120.0000");
        awaitEventsDone();
    }

    @Test
    @DisplayName("版本化合同未双签时 PR→PO 转单被拒（CONTRACT_NOT_SIGNED）")
    void prToPoRejectsUnsignedVersionedContract() {
        Long contractId = versionService.init(TENANT, initReq("100.0000", "条款A"), 42L).contractId();
        Long v1 = versionService.list(TENANT, contractId, null).get(0).id();
        versionService.submit(TENANT, v1, 42L);
        versionService.sign(TENANT, v1, new ContractVersionDtos.SignRequest(
                "BUYER", "采购甲", "ESIGN-1", versionService.digest(TENANT, v1).digest()), 42L);
        // 模拟主表已 ACTIVE 但版本未双签
        jdbc.update("UPDATE t_purchase_contract SET contract_status='ACTIVE' WHERE id=?", contractId);

        Long requestId = seedApprovedRequest();
        assertThatThrownBy(() -> orderService.createFromRequest(TENANT, requestId,
                new ProcurementDtos.ConvertRequest(SUPPLIER, contractId, LocalDate.now().plusDays(5), "未双签")))
                .isInstanceOf(ProcurementException.class)
                .extracting("errorCode").isEqualTo(ProcurementErrorCode.CONTRACT_NOT_SIGNED);
    }

    // ==================== helpers ====================

    private ProcurementDtos.CreateContractRequest initReq(String amount, String terms) {
        return new ProcurementDtos.CreateContractRequest(SUPPLIER, new BigDecimal(amount), "CNY",
                LocalDate.now().minusDays(1), LocalDate.now().plusDays(30), terms);
    }

    private long seedApprovedRequest() {
        String requestId = "PR-CV-" + SUFFIX + "-" + UUID.randomUUID().toString().substring(0, 6);
        var created = requestService.create(TENANT, new ProcurementDtos.CreateRequestRequest(
                requestId, 42L, "MATERIAL", new BigDecimal("100.0000"), "CNY", "4.51 验收",
                List.of(new ProcurementDtos.RequestItemRequest(
                        "SKU-CV-" + SUFFIX, "测试物料", new BigDecimal("10"), new BigDecimal("10"), "EA"))));
        requestService.submit(TENANT, created.id());
        requestService.approve(TENANT, created.id(), new ProcurementDtos.DecisionRequest(7L, "DIRECTOR", "同意"));
        return created.id();
    }

    private void awaitEventsDone() {
        for (int i = 0; i < 40; i++) {
            Integer pending = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM t_event_outbox WHERE aggregate_type='CONTRACT_VERSION' "
                            + "AND status IN ('PENDING','PROCESSING') AND deleted=0", Integer.class);
            if (pending == 0) return;
            try {
                Thread.sleep(250);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        Integer dead = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_event_outbox WHERE aggregate_type='CONTRACT_VERSION' "
                        + "AND status='DEAD_LETTER' AND deleted=0", Integer.class);
        assertThat(dead).as("不应有合同版本事件死信").isZero();
    }

    private void clean() {
        jdbc.update("DELETE FROM t_event_outbox WHERE aggregate_type='CONTRACT_VERSION'");
        jdbc.update("DELETE FROM t_contract_signature WHERE tenant_id=? AND contract_id > 100000000", TENANT);
        jdbc.update("DELETE FROM t_contract_version WHERE tenant_id=? AND contract_id > 100000000", TENANT);
        jdbc.update("DELETE FROM t_purchase_order_item WHERE tenant_id=? AND po_id > 100000000", TENANT);
        jdbc.update("DELETE FROM t_purchase_order WHERE tenant_id=? AND id > 100000000", TENANT);
        jdbc.update("DELETE FROM t_purchase_request_item WHERE tenant_id=? AND pr_id > 100000000", TENANT);
        jdbc.update("DELETE FROM t_purchase_request WHERE tenant_id=? AND id > 100000000", TENANT);
        jdbc.update("DELETE FROM t_purchase_contract WHERE tenant_id=? AND id > 100000000", TENANT);
    }
}
