package com.lumen.integration;

import com.lumen.common.tenant.TenantContext;
import com.lumen.handling.HandlingErrorCode;
import com.lumen.handling.HandlingException;
import com.lumen.handling.dto.HandlingDtos;
import com.lumen.handling.service.HandlingResourceService;
import com.lumen.handling.service.TransitHubService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Iteration 4.42 — 枢纽/资源 CRUD 全链路 IT（真实库，走 service 而不走 HTTP）。
 *
 * <p>锁：create → list 全量/筛选 → update → 占用中不可删 → 删除 → 引用中枢纽不可删 → 删除枢纽。
 * 端点路径/权限/@Audit 由 lumen-handling 的 controller 契约测试锁定。
 */
@DisplayName("Handling 枢纽/资源 CRUD IT (4.42)")
class HandlingCrudIT extends IntegrationBase {

    @Autowired private TransitHubService hubService;
    @Autowired private HandlingResourceService resourceService;
    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        TenantContext.set(1L);
        cleanup();
    }

    @AfterEach
    void tearDown() {
        cleanup();
        TenantContext.clear();
    }

    @Test
    @DisplayName("枢纽/资源 CRUD 全链路：创建、全量列表、更新、占用/引用拒绝、删除")
    void crudFullChain() {
        HandlingDtos.HubView hub = hubService.create(1L, new HandlingDtos.HubUpsertRequest(
                "4.42-IT-HUB", "测试枢纽", "YARD", "CN", "华东", "测试地址",
                new BigDecimal("100.0000"), null));
        assertThat(hub.hubNo()).isEqualTo("4.42-IT-HUB");
        assertThat(hub.hubStatus()).isEqualTo("NORMAL");

        HandlingDtos.ResourceView idle = resourceService.create(1L, new HandlingDtos.ResourceUpsertRequest(
                "4.42-IT-RES-1", "DOCK", new BigDecimal("50"), hub.id(), "空闲资源"));
        HandlingDtos.ResourceView busy = resourceService.create(1L, new HandlingDtos.ResourceUpsertRequest(
                "4.42-IT-RES-2", "EQUIPMENT", new BigDecimal("10"), hub.id(), "占用资源"));
        assertThat(idle.resStatus()).isEqualTo("IDLE");

        // 直接置占用态（避免走 outbox 事件），验证全量列表确实包含占用中资源
        jdbc.update("UPDATE t_handling_resource SET res_status='OCCUPIED', occupied_by='OP-4.42' WHERE id=?", busy.id());

        List<HandlingDtos.ResourceView> all = resourceService.list(1L, hub.id(), null);
        assertThat(all).extracting(HandlingDtos.ResourceView::resourceNo)
                .containsExactlyInAnyOrder("4.42-IT-RES-1", "4.42-IT-RES-2");
        assertThat(resourceService.list(1L, null, "OCCUPIED"))
                .extracting(HandlingDtos.ResourceView::resourceNo).contains("4.42-IT-RES-2");

        HandlingDtos.HubView updatedHub = hubService.update(1L, hub.id(), new HandlingDtos.HubUpsertRequest(
                null, "测试枢纽(改)", null, null, null, null, null, "MAINTENANCE"));
        assertThat(updatedHub.hubName()).isEqualTo("测试枢纽(改)");
        assertThat(updatedHub.hubStatus()).isEqualTo("MAINTENANCE");

        HandlingDtos.ResourceView updatedRes = resourceService.update(1L, idle.id(),
                new HandlingDtos.ResourceUpsertRequest(null, "FORKLIFT", new BigDecimal("3"), hub.id(), "改备注"));
        assertThat(updatedRes.resourceType()).isEqualTo("FORKLIFT");
        assertThat(updatedRes.resStatus()).isEqualTo("IDLE");

        // 占用中资源不可删
        assertThatThrownBy(() -> resourceService.delete(1L, busy.id()))
                .isInstanceOf(HandlingException.class)
                .extracting(e -> ((HandlingException) e).getErrorCode())
                .isEqualTo(HandlingErrorCode.RESOURCE_IN_USE);

        // 仍有资源引用时枢纽不可删
        assertThatThrownBy(() -> hubService.delete(1L, hub.id()))
                .isInstanceOf(HandlingException.class)
                .extracting(e -> ((HandlingException) e).getErrorCode())
                .isEqualTo(HandlingErrorCode.HUB_IN_USE);

        // 模拟释放（直接置回 IDLE，避免走 outbox 事件）后占用过的资源才可删
        jdbc.update("UPDATE t_handling_resource SET res_status='IDLE', occupied_by=NULL WHERE id=?", busy.id());
        resourceService.delete(1L, idle.id());
        resourceService.delete(1L, busy.id());
        hubService.delete(1L, hub.id());

        assertThatThrownBy(() -> hubService.get(1L, hub.id()))
                .isInstanceOf(HandlingException.class)
                .extracting(e -> ((HandlingException) e).getErrorCode())
                .isEqualTo(HandlingErrorCode.HUB_NOT_FOUND);
    }

    @Test
    @DisplayName("枢纽编号重复抛 DUPLICATE_NO，资源引用不存在枢纽抛 HUB_NOT_FOUND")
    void duplicateAndMissingHub() {
        HandlingDtos.HubView hub = hubService.create(1L, new HandlingDtos.HubUpsertRequest(
                "4.42-IT-DUP", "重复编号枢纽", null, null, null, null, null, null));

        assertThatThrownBy(() -> hubService.create(1L, new HandlingDtos.HubUpsertRequest(
                "4.42-IT-DUP", "第二次", null, null, null, null, null, null)))
                .isInstanceOf(HandlingException.class)
                .extracting(e -> ((HandlingException) e).getErrorCode())
                .isEqualTo(HandlingErrorCode.DUPLICATE_NO);

        assertThatThrownBy(() -> resourceService.create(1L, new HandlingDtos.ResourceUpsertRequest(
                "4.42-IT-RES-BAD", "DOCK", null, 9_942_001L, null)))
                .isInstanceOf(HandlingException.class)
                .extracting(e -> ((HandlingException) e).getErrorCode())
                .isEqualTo(HandlingErrorCode.HUB_NOT_FOUND);
    }

    private void cleanup() {
        try {
            jdbc.update("DELETE FROM t_handling_resource WHERE resource_no LIKE '4.42-IT-%'");
            jdbc.update("DELETE FROM t_transit_hub WHERE hub_no LIKE '4.42-IT-%'");
        } catch (Exception ignored) {
            // 清理失败不影响断言结果
        }
    }
}
