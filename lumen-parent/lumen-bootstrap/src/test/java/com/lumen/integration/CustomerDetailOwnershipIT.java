package com.lumen.integration;

import com.lumen.common.tenant.TenantContext;
import com.lumen.handling.HandlingException;
import com.lumen.handling.dto.HandlingDtos;
import com.lumen.handling.service.TransshipmentService;
import com.lumen.reverse.ReverseException;
import com.lumen.reverse.dto.ReverseDtos;
import com.lumen.reverse.service.ReturnOrderService;
import com.lumen.reverse.service.ReturnRequestService;
import com.lumen.segment.SegmentException;
import com.lumen.segment.dto.SegmentDtos;
import com.lumen.segment.service.SegmentService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Iteration 4.40 — 客户侧段/任务/质检详情归属校验集成测试.
 *
 * <p>路线图把「每个新端点都要写归属测试」列为本片风险，所以用真实库锁三件事：
 * <ol>
 *   <li>客户 A 能读到自己的段 / 转运任务 / 质检记录。</li>
 *   <li>客户 B 读同一批 id 一律被拒（域 CUSTOMER_MISMATCH 403），读不到任何业务内容。</li>
 *   <li>不存在的 id 抛各域 NOT_FOUND 404。</li>
 * </ol>
 * 端点权限码与委托链路由各模块的 controller 契约测试锁定。
 */
@DisplayName("Customer 段/任务/质检详情归属 IT (4.40)")
class CustomerDetailOwnershipIT extends IntegrationBase {

    private static final long ORDER_ID = 9_400_001L;
    private static final long SEGMENT_ID = 9_400_002L;
    private static final long TASK_ID = 9_400_003L;
    private static final long REQUEST_ID = 9_400_004L;
    private static final long RETURN_ORDER_ID = 9_400_005L;
    private static final long INSPECTION_ID = 9_400_006L;
    private static final long CUSTOMER_A = 9_400_101L;
    private static final long CUSTOMER_B = 9_400_102L;

    @Autowired private SegmentService segmentService;
    @Autowired private TransshipmentService transshipmentService;
    @Autowired private ReturnOrderService returnOrderService;
    @Autowired private ReturnRequestService returnRequestService;
    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        TenantContext.set(1L);
        seed();
    }

    @AfterEach
    void tearDown() {
        try {
            jdbc.update("DELETE FROM t_return_inspection WHERE id = ?", INSPECTION_ID);
            jdbc.update("DELETE FROM t_return_order WHERE id = ?", RETURN_ORDER_ID);
            jdbc.update("DELETE FROM t_return_request WHERE id = ?", REQUEST_ID);
            jdbc.update("DELETE FROM t_transshipment_task WHERE id = ?", TASK_ID);
            jdbc.update("DELETE FROM t_order_segment WHERE id = ?", SEGMENT_ID);
            jdbc.update("DELETE FROM t_order WHERE id = ?", ORDER_ID);
        } catch (Exception ignored) {
            // 清理失败不影响断言结果
        }
        TenantContext.clear();
    }

    private void seed() {
        jdbc.update("INSERT INTO t_order (id, tenant_id, order_no, business_type, customer_id, "
                        + "trade_direction, incoterms, service_type, order_status) "
                        + "VALUES (?, 1, '4.40-IT-ORDER', 'FCL', ?, 'EXPORT', 'FOB', 'DOOR_DOOR', 'CONFIRMED')",
                ORDER_ID, CUSTOMER_A);
        jdbc.update("INSERT INTO t_order_segment (id, tenant_id, order_id, segment_no, "
                        + "segment_no_label, segment_mode, segment_status, request_id, remark) "
                        + "VALUES (?, 1, ?, 1, 'SEG-4.40-IT', 'SEA', 'IN_TRANSIT', '4.40-seg', '段备注')",
                SEGMENT_ID, ORDER_ID);
        jdbc.update("INSERT INTO t_transshipment_task (id, tenant_id, task_no, order_id, "
                        + "ts_mode, ts_status, request_id, remark) "
                        + "VALUES (?, 1, 'TSK-4.40-IT', ?, 'TRUCK', 'LOADING', '4.40-task', '任务备注')",
                TASK_ID, ORDER_ID);
        jdbc.update("INSERT INTO t_return_request (id, tenant_id, return_no, request_id, "
                        + "customer_id, order_id, return_type, request_status) "
                        + "VALUES (?, 1, 'RR-4.40-IT', '4.40-req', ?, ?, 'QUALITY', 'APPROVED')",
                REQUEST_ID, CUSTOMER_A, ORDER_ID);
        jdbc.update("INSERT INTO t_return_order (id, tenant_id, return_order_no, request_ref, "
                        + "origin_type, return_order_status) "
                        + "VALUES (?, 1, 'RO-4.40-IT', ?, 'RETURN', 'INSPECTING')",
                RETURN_ORDER_ID, REQUEST_ID);
        jdbc.update("INSERT INTO t_return_inspection (id, tenant_id, return_order_id, "
                        + "inspected_by, result, disposition, remark) "
                        + "VALUES (?, 1, ?, 8, 'PASS', 'RESTOCKED', '质检备注')",
                INSPECTION_ID, RETURN_ORDER_ID);
    }

    /** 客户侧质检端点的归属校验链路：取逆向单 → 按 requestRef 校验申请归属 → 才返回质检记录。 */
    private List<ReverseDtos.InspectionView> inspectionsForCustomer(long customerId) {
        ReverseDtos.OrderView order = returnOrderService.get(1L, RETURN_ORDER_ID);
        returnRequestService.getOwned(1L, order.requestRef(), customerId);
        return returnOrderService.inspections(1L, RETURN_ORDER_ID);
    }

    @Test
    @DisplayName("客户 A 可读自己的段 / 转运任务 / 质检记录")
    void ownedCustomer_readsAllThreeDetails() {
        SegmentDtos.View seg = segmentService.getOwned(1L, SEGMENT_ID, CUSTOMER_A);
        assertThat(seg.segmentNoLabel()).isEqualTo("SEG-4.40-IT");
        assertThat(seg.orderId()).isEqualTo(ORDER_ID);
        assertThat(seg.remark()).isEqualTo("段备注");

        HandlingDtos.TaskView task = transshipmentService.getOwned(1L, TASK_ID, CUSTOMER_A);
        assertThat(task.taskNo()).isEqualTo("TSK-4.40-IT");
        assertThat(task.orderId()).isEqualTo(ORDER_ID);
        assertThat(task.remark()).isEqualTo("任务备注");

        List<ReverseDtos.InspectionView> inspections = inspectionsForCustomer(CUSTOMER_A);
        assertThat(inspections).hasSize(1);
        assertThat(inspections.get(0).result()).isEqualTo("PASS");
        assertThat(inspections.get(0).disposition()).isEqualTo("RESTOCKED");
    }

    @Test
    @DisplayName("客户 B 读同一批 id 一律拒绝且不泄露业务内容")
    void otherCustomer_rejectedEverywhere() {
        assertThatThrownBy(() -> segmentService.getOwned(1L, SEGMENT_ID, CUSTOMER_B))
                .isInstanceOf(SegmentException.class)
                .hasMessageContaining("不属于当前客户");
        assertThatThrownBy(() -> transshipmentService.getOwned(1L, TASK_ID, CUSTOMER_B))
                .isInstanceOf(HandlingException.class)
                .hasMessageContaining("不属于当前客户");
        assertThatThrownBy(() -> inspectionsForCustomer(CUSTOMER_B))
                .isInstanceOf(ReverseException.class)
                .hasMessageContaining("客户不匹配");
    }

    @Test
    @DisplayName("不存在的 id 抛对应域 NOT_FOUND")
    void missingIds_throwNotFound() {
        assertThatThrownBy(() -> segmentService.getOwned(1L, 9_499_999L, CUSTOMER_A))
                .isInstanceOf(SegmentException.class)
                .hasMessageContaining("不存在");
        assertThatThrownBy(() -> transshipmentService.getOwned(1L, 9_499_999L, CUSTOMER_A))
                .isInstanceOf(HandlingException.class)
                .hasMessageContaining("不存在");
        assertThatThrownBy(() -> returnOrderService.inspections(1L, 9_499_999L))
                .isInstanceOf(ReverseException.class);
    }
}
