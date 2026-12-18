package com.lumen.integration;

import com.lumen.common.tenant.TenantContext;
import com.lumen.dispatch.dto.DeliveryOrderDtos.CreateDeliveryOrderRequest;
import com.lumen.dispatch.entity.WmsDeliveryOrder;
import com.lumen.dispatch.exception.DeliveryOrderNotFoundException;
import com.lumen.dispatch.exception.DispatchException;
import com.lumen.dispatch.service.DeliveryOrderService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Iteration 4.39 — 城配单显式关联委托单 (freight_order_id) 集成测试.
 *
 * <p>锁三件事：
 * <ol>
 *   <li>V55 迁移确实落库（flyway_schema_history + information_schema 列/索引）。</li>
 *   <li>服务层关联 → 读取 → 解除闭环（含 null 真正写回 DB —— 依赖
 *       {@code @TableField(updateStrategy=IGNORED)}，单测 mock mapper 测不到）。</li>
 *   <li>门户详情 {@code getDetailForCustomer} 返回 freightOrderId（归属校验仍生效）。</li>
 * </ol>
 */
@DisplayName("DeliveryOrder freight_order_id 显式关联 IT (4.39)")
class DeliveryOrderFreightOrderLinkIT extends IntegrationBase {

    @Autowired private DeliveryOrderService deliveryOrderService;
    @Autowired private JdbcTemplate jdbc;

    private long createdId = -1L;

    @BeforeEach
    void setUp() {
        TenantContext.set(1L);
    }

    @AfterEach
    void tearDown() {
        try {
            if (createdId > 0) {
                jdbc.update("DELETE FROM wms_delivery_order WHERE id = ?", createdId);
            }
        } catch (Exception ignored) {
            // 清理失败不影响断言结果
        }
        TenantContext.clear();
    }

    private WmsDeliveryOrder createOrder() {
        CreateDeliveryOrderRequest req = new CreateDeliveryOrderRequest();
        req.setSourceNo("4.39-IT-" + System.nanoTime());
        req.setWarehouseId(1L);
        req.setTotalWeightKg(new BigDecimal("10"));
        req.setTotalVolumeM3(new BigDecimal("1"));
        req.setStopCount(0);
        WmsDeliveryOrder o = deliveryOrderService.create(req);
        createdId = o.getId();
        return o;
    }

    @Test
    @DisplayName("V55 已应用：freight_order_id 列可空 bigint + 复合索引存在")
    void v55_applied_columnAndIndexExist() {
        Integer versionCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '55' AND success = 1",
                Integer.class);
        assertThat(versionCount).as("flyway_schema_history 应有 V55 success=1").isEqualTo(1);

        Map<String, Object> col = jdbc.queryForMap(
                "SELECT DATA_TYPE, IS_NULLABLE FROM information_schema.COLUMNS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wms_delivery_order' "
                        + "AND COLUMN_NAME = 'freight_order_id'");
        assertThat(col.get("DATA_TYPE").toString()).isEqualToIgnoringCase("bigint");
        assertThat(col.get("IS_NULLABLE")).isEqualTo("YES");

        Integer idxCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.STATISTICS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wms_delivery_order' "
                        + "AND INDEX_NAME = 'idx_wms_delivery_order_freight_order'",
                Integer.class);
        assertThat(idxCount).as("(tenant_id, freight_order_id) 复合索引应存在").isEqualTo(2);
    }

    @Test
    @DisplayName("link → ref → unlink 闭环；非法值 / 不存在 id 报错")
    void linkReadUnlink_roundTrip() {
        WmsDeliveryOrder order = createOrder();
        Long id = order.getId();

        assertThat(deliveryOrderService.getOrderRef(id)).as("新单未关联").isNull();

        deliveryOrderService.linkOrderRef(id, 90001L);
        assertThat(deliveryOrderService.getOrderRef(id)).isEqualTo(90001L);
        Long dbVal = jdbc.queryForObject(
                "SELECT freight_order_id FROM wms_delivery_order WHERE id = ?", Long.class, id);
        assertThat(dbVal).isEqualTo(90001L);
        // 元数据操作：不改状态
        assertThat(deliveryOrderService.get(id).getStatus()).isEqualTo("PENDING_DISPATCH");

        // 解除关联：null 必须真正写回 DB（IGNORED 策略）
        deliveryOrderService.linkOrderRef(id, null);
        assertThat(deliveryOrderService.getOrderRef(id)).isNull();
        Long dbNull = jdbc.queryForObject(
                "SELECT freight_order_id FROM wms_delivery_order WHERE id = ?", Long.class, id);
        assertThat(dbNull).isNull();

        // 非法值
        assertThatThrownBy(() -> deliveryOrderService.linkOrderRef(id, 0L))
                .isInstanceOf(DispatchException.class)
                .hasMessageContaining("freightOrderId");
        // 不存在
        assertThatThrownBy(() -> deliveryOrderService.linkOrderRef(999_999_999L, 123L))
                .isInstanceOf(DeliveryOrderNotFoundException.class);
        assertThatThrownBy(() -> deliveryOrderService.getOrderRef(999_999_999L))
                .isInstanceOf(DeliveryOrderNotFoundException.class);
    }

    @Test
    @DisplayName("门户详情返回 freightOrderId；跨客户仍拒绝")
    void portalDetail_includesFreightOrderId_andKeepsOwnershipCheck() {
        WmsDeliveryOrder order = createOrder();
        Long id = order.getId();
        long customerId = 987_654L;
        jdbc.update("UPDATE wms_delivery_order SET customer_id = ? WHERE id = ?", customerId, id);

        deliveryOrderService.linkOrderRef(id, 90002L);

        Map<String, Object> owned = deliveryOrderService.getDetailForCustomer(1L, customerId, id);
        assertThat(owned.get("freightOrderId")).isEqualTo(90002L);

        assertThatThrownBy(() -> deliveryOrderService.getDetailForCustomer(1L, customerId + 1, id))
                .isInstanceOf(DeliveryOrderNotFoundException.class);
    }
}
