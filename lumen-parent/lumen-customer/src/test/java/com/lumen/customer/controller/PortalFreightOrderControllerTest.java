package com.lumen.customer.controller;

import com.lumen.common.api.PageResult;
import com.lumen.customer.dto.PortalCancelFreightOrderRequest;
import com.lumen.customer.dto.PortalFreightOrderRequest;
import com.lumen.customer.security.CustomerContext;
import com.lumen.order.OrderConstants;
import com.lumen.order.dto.CargoRequest;
import com.lumen.order.dto.CargoView;
import com.lumen.order.dto.CreateOrderRequest;
import com.lumen.order.dto.OrderDetailView;
import com.lumen.order.dto.OrderView;
import com.lumen.order.dto.ServiceItemRequest;
import com.lumen.order.dto.ServiceItemView;
import com.lumen.order.dto.UpdateOrderRequest;
import com.lumen.order.service.OrderService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 门户货运委托单 controller 单测 (Iteration 4.6, Task 7).
 *
 * <p><b>为什么本类必须存在</b> —— 计划 Step 7 原本打算不写单测, 把门户 6 个端点
 * 的行为全推给 Task 8 的 IT。但<b>读出侧的内部成本裁剪</b>是靠
 * {@code OrderDetailView.withServiceItems} (41 个组件<b>按位置</b>复制) 实现的 ——
 * 位置传错编译器查不出来, 而且 Task 8 的 IT 跑在 bootstrap 全栈上, 慢且贵。
 * 所以这里用<b>哨兵值</b>把「按位置传参」这件事钉死。
 *
 * <p><b>身份注入方式</b>: {@code PortalIdentity.requireCounterpartyId()} 内部读
 * {@code CustomerContext.requireCustomerId()}, 而 {@code CustomerContext} 是
 * {@code ThreadLocal} 静态容器 —— 所以直接 {@code CustomerContext.set(userId, customerId)}
 * 设上、{@code CustomerContext.clear()} 收尾即可, 不必 mock 静态工具。
 */
class PortalFreightOrderControllerTest {

    private static final Long USER_ID = 7L;
    private static final Long CUSTOMER_ID = 42L;

    private OrderService orderService;
    private PortalFreightOrderController controller;

    @BeforeEach
    void setUp() {
        orderService = mock(OrderService.class);
        controller = new PortalFreightOrderController(orderService);
        CustomerContext.set(USER_ID, CUSTOMER_ID);
    }

    @AfterEach
    void tearDown() {
        CustomerContext.clear();
    }

    // ------------------------------------------------------------ 读出侧裁剪

    /**
     * 门户详情端点**不能**把我方成本 (costAmount) 与我方供应商 (supplierId) 返给客户。
     */
    @Test
    void detail_stripsInternalCostFromServiceItems_keepsTheRest() {
        OrderDetailView detail = detailWithCost();
        when(orderService.getOwned(1L, CUSTOMER_ID)).thenReturn(detail);

        OrderDetailView got = controller.detail(1L).getData();

        assertThat(got.serviceItems()).hasSize(1);
        ServiceItemView item = got.serviceItems().get(0);
        // 内部成本被摘掉
        assertThat(item.supplierId()).isNull();
        assertThat(item.costAmount()).isNull();
        // 其余 12 个组件原样保留
        assertThat(item.id()).isEqualTo(9001L);
        assertThat(item.feeType()).isEqualTo("OCEAN_FREIGHT");
        assertThat(item.feeName()).isEqualTo("海运费");
        assertThat(item.feeCategory()).isEqualTo("FREIGHT");
        assertThat(item.calcBasis()).isEqualTo("PER_CONTAINER");
        assertThat(item.qty()).isEqualByComparingTo("2");
        assertThat(item.unitPrice()).isEqualByComparingTo("1500.00");
        assertThat(item.amount()).isEqualByComparingTo("3000.00");
        assertThat(item.currencyCode()).isEqualTo("CNY");
        assertThat(item.isMandatory()).isEqualTo(1);
        assertThat(item.source()).isEqualTo("INTERNAL");
        assertThat(item.remark()).isEqualTo("整柜");
        // withServiceItems: 41 个组件里除 serviceItems 外的 40 个原样保留
        // (此处抽查 orderNo / customerId / orderStatus / allowedNextStates / cargo)
        assertThat(got.orderNo()).isEqualTo("ORD-20261110-000001");
        assertThat(got.customerId()).isEqualTo(CUSTOMER_ID);
        assertThat(got.orderStatus()).isEqualTo("DRAFT");
        // DRAFT 态门户只下发 CANCELLED (客户能自助撤的只有 DRAFT / PENDING_CONFIRM)
        assertThat(got.allowedNextStates()).containsExactly("CANCELLED");
        assertThat(got.cargo()).hasSize(1);
    }

    /** confirm / cancel 也返回 OrderDetailView —— 同样不能带成本。 */
    @Test
    void confirm_stripsInternalCostFromServiceItems() {
        when(orderService.confirmOwned(1L, CUSTOMER_ID)).thenReturn(detailWithCost());

        OrderDetailView got = controller.confirm(1L).getData();

        assertThat(got.serviceItems().get(0).supplierId()).isNull();
        assertThat(got.serviceItems().get(0).costAmount()).isNull();
        assertThat(got.orderNo()).isEqualTo("ORD-20261110-000001");
    }

    @Test
    void cancel_stripsInternalCostFromServiceItems() {
        when(orderService.cancelOwned(1L, CUSTOMER_ID, "客户临时改期")).thenReturn(detailWithCost());

        OrderDetailView got = controller.cancel(1L,
                new PortalCancelFreightOrderRequest("客户临时改期")).getData();

        assertThat(got.serviceItems().get(0).supplierId()).isNull();
        assertThat(got.serviceItems().get(0).costAmount()).isNull();
        assertThat(got.orderNo()).isEqualTo("ORD-20261110-000001");
    }

    // ------------------------------------------------------------ 门户视图的 allowedNextStates 收窄

    /**
     * 门户下发的 allowedNextStates 只能是「客户能触发的那一组」——
     * 管理端那张整张状态机的出边 (含 VOID / IN_OPERATION / SETTLED / CLOSED)
     * 直接返给客户等于把我方内部流转暴露出去。
     */
    @Test
    void detail_allowedNextStates_narrowedToCustomerActions_draft() {
        when(orderService.getOwned(1L, CUSTOMER_ID))
                .thenReturn(detailWithStatus("DRAFT", List.of("PENDING_CONFIRM", "CANCELLED", "VOID")));

        OrderDetailView got = controller.detail(1L).getData();

        assertThat(got.allowedNextStates()).containsExactly("CANCELLED");
    }

    /** PENDING_CONFIRM —— 客户能「确认」也能「取消」。 */
    @Test
    void detail_allowedNextStates_narrowedToCustomerActions_pendingConfirm() {
        when(orderService.getOwned(1L, CUSTOMER_ID)).thenReturn(detailWithStatus(
                "PENDING_CONFIRM", List.of("CONFIRMED", "DRAFT", "CANCELLED", "VOID")));

        OrderDetailView got = controller.detail(1L).getData();

        assertThat(got.allowedNextStates()).containsExactly("CONFIRMED", "CANCELLED");
    }

    /**
     * CONFIRMED —— 门户**不能**下发 CANCELLED。
     *
     * <p>V42 里 {@code CONFIRMED → CANCELLED} 是 {@code role:order_supervisor} 的主管动作,
     * 直接下发会让前端在已确认的单上渲染出「取消委托」按钮, 客户一点必撞 409。
     */
    @Test
    void detail_allowedNextStates_narrowedToCustomerActions_confirmed() {
        when(orderService.getOwned(1L, CUSTOMER_ID)).thenReturn(detailWithStatus(
                "CONFIRMED", List.of("IN_OPERATION", "CANCELLED", "VOID")));

        OrderDetailView got = controller.detail(1L).getData();

        assertThat(got.allowedNextStates()).isEmpty();
    }

    /**
     * <b>一致性测试</b> —— 门户端的「可撤单 / 可确认状态」只允许有一份口径:
     * {@link OrderConstants#PORTAL_CANCELABLE_STATES} / {@link OrderConstants#PORTAL_CONFIRMABLE_STATES}。
     *
     * <p>门户的按钮可见性 (本类的 {@code portalNextStates}) 与 order 域的放行闸
     * ({@code OrderServiceImpl.requirePortalCancelable}) 分属两个模块, 任何一边
     * 单独改动都会造成「前端亮出取消按钮、点下去 409」或「能撤却不给按钮」。
     * 所以这里把两份口径钉在一起: 对全部 9 个状态逐个断言
     * 「下发 {@code CANCELLED} ⟺ 属可撤集合」、「下发 {@code CONFIRMED} ⟺ 属可确认集合」。
     */
    @Test
    void portalNextStates_alwaysMatchesTheOrderDomainConstants() {
        for (String status : OrderConstants.STATES) {
            when(orderService.getOwned(1L, CUSTOMER_ID)).thenReturn(detailWithStatus(
                    status, List.of("PENDING_CONFIRM", "CONFIRMED", "CANCELLED", "VOID", "IN_OPERATION")));

            List<String> next = controller.detail(1L).getData().allowedNextStates();

            assertThat(next.contains(OrderConstants.STATUS_CANCELLED))
                    .as("状态 %s 的 CANCELLED 可见性必须与 PORTAL_CANCELABLE_STATES 一致", status)
                    .isEqualTo(OrderConstants.PORTAL_CANCELABLE_STATES.contains(status));
            assertThat(next.contains(OrderConstants.STATUS_CONFIRMED))
                    .as("状态 %s 的 CONFIRMED 可见性必须与 PORTAL_CONFIRMABLE_STATES 一致", status)
                    .isEqualTo(OrderConstants.PORTAL_CONFIRMABLE_STATES.contains(status));
        }
    }

    // ------------------------------------------------------------ 哨兵测试

    /**
     * <b>哨兵测试</b> —— {@code OrderDetailView.withServiceItems} 按<b>位置</b>复制
     * 41 个组件, 同类型参数传错位置编译器查不出来 (全是 String / LocalDateTime)。
     * 所以给每个组件一个<b>可区分</b>的哨兵值 (同类型的也不同), 复制后逐一断言。
     *
     * <p>这条测试在「把 businessType 与 tradeDirection 写反」时必须转红。
     */
    @Test
    void withServiceItems_sentinel_keepsAllOther40Components() {
        OrderDetailView original = sentinelDetail();
        List<ServiceItemView> newItems = List.of(
                new ServiceItemView(9001L, "OCEAN_FREIGHT", "海运费", "FREIGHT", "PER_CONTAINER",
                        new BigDecimal("2"), new BigDecimal("1500.00"), new BigDecimal("3000.00"),
                        "CNY", null, null, 1, "INTERNAL", "整柜"));

        OrderDetailView copy = original.withServiceItems(newItems);

        // --- 41 个组件里除 serviceItems 外的 40 个逐一等于原值 ---
        assertThat(copy.id()).isEqualTo(original.id());
        assertThat(copy.orderNo()).isEqualTo(original.orderNo());
        assertThat(copy.customerId()).isEqualTo(original.customerId());
        assertThat(copy.businessType()).isEqualTo(original.businessType());
        assertThat(copy.tradeDirection()).isEqualTo(original.tradeDirection());
        assertThat(copy.incoterms()).isEqualTo(original.incoterms());
        assertThat(copy.serviceType()).isEqualTo(original.serviceType());
        assertThat(copy.originAddress()).isEqualTo(original.originAddress());
        assertThat(copy.destAddress()).isEqualTo(original.destAddress());
        assertThat(copy.totalQty()).isEqualByComparingTo(original.totalQty());
        assertThat(copy.totalWeightKg()).isEqualByComparingTo(original.totalWeightKg());
        assertThat(copy.totalVolumeCbm()).isEqualByComparingTo(original.totalVolumeCbm());
        assertThat(copy.orderStatus()).isEqualTo(original.orderStatus());
        assertThat(copy.settlementCurrency()).isEqualTo(original.settlementCurrency());
        assertThat(copy.etd()).isEqualTo(original.etd());
        assertThat(copy.eta()).isEqualTo(original.eta());
        assertThat(copy.createdAt()).isEqualTo(original.createdAt());
        assertThat(copy.cargoReadyDate()).isEqualTo(original.cargoReadyDate());
        assertThat(copy.containerQty()).isEqualTo(original.containerQty());
        assertThat(copy.containerTypeCode()).isEqualTo(original.containerTypeCode());
        assertThat(copy.marksAndNos()).isEqualTo(original.marksAndNos());
        assertThat(copy.cargoDescription()).isEqualTo(original.cargoDescription());
        assertThat(copy.isDangerous()).isEqualTo(original.isDangerous());
        assertThat(copy.isOversized()).isEqualTo(original.isOversized());
        assertThat(copy.temperatureRange()).isEqualTo(original.temperatureRange());
        assertThat(copy.remark()).isEqualTo(original.remark());
        assertThat(copy.cancelReason()).isEqualTo(original.cancelReason());
        assertThat(copy.closeReason()).isEqualTo(original.closeReason());
        assertThat(copy.voidReason()).isEqualTo(original.voidReason());
        assertThat(copy.submittedAt()).isEqualTo(original.submittedAt());
        assertThat(copy.confirmedAt()).isEqualTo(original.confirmedAt());
        assertThat(copy.deliveredAt()).isEqualTo(original.deliveredAt());
        assertThat(copy.settledAt()).isEqualTo(original.settledAt());
        assertThat(copy.closedAt()).isEqualTo(original.closedAt());
        assertThat(copy.createdBy()).isEqualTo(original.createdBy());
        assertThat(copy.updatedBy()).isEqualTo(original.updatedBy());
        assertThat(copy.createdChannel()).isEqualTo(original.createdChannel());
        assertThat(copy.cargo()).isEqualTo(original.cargo());
        assertThat(copy.allowedNextStates()).isEqualTo(original.allowedNextStates());
        assertThat(copy.editable()).isEqualTo(original.editable());
        // --- 被替换的那一个 ---
        assertThat(copy.serviceItems()).isEqualTo(newItems);
    }

    /**
     * <b>哨兵测试</b> —— {@code OrderDetailView.withAllowedNextStates} 同样是按<b>位置</b>
     * 复制 41 个组件。门户端靠它收窄 allowedNextStates, 一旦位置串了,
     * 客户看到的单子就会缺字段 (订单号 / 状态 / 时间戳全错), 编译器查不出来。
     */
    @Test
    void withAllowedNextStates_sentinel_keepsAllOther40Components() {
        OrderDetailView original = sentinelDetail();
        List<String> newStates = List.of("CANCELLED");

        OrderDetailView copy = original.withAllowedNextStates(newStates);

        // --- 41 个组件里除 allowedNextStates 外的 40 个逐一等于原值 ---
        assertThat(copy.id()).isEqualTo(original.id());
        assertThat(copy.orderNo()).isEqualTo(original.orderNo());
        assertThat(copy.customerId()).isEqualTo(original.customerId());
        assertThat(copy.businessType()).isEqualTo(original.businessType());
        assertThat(copy.tradeDirection()).isEqualTo(original.tradeDirection());
        assertThat(copy.incoterms()).isEqualTo(original.incoterms());
        assertThat(copy.serviceType()).isEqualTo(original.serviceType());
        assertThat(copy.originAddress()).isEqualTo(original.originAddress());
        assertThat(copy.destAddress()).isEqualTo(original.destAddress());
        assertThat(copy.totalQty()).isEqualByComparingTo(original.totalQty());
        assertThat(copy.totalWeightKg()).isEqualByComparingTo(original.totalWeightKg());
        assertThat(copy.totalVolumeCbm()).isEqualByComparingTo(original.totalVolumeCbm());
        assertThat(copy.orderStatus()).isEqualTo(original.orderStatus());
        assertThat(copy.settlementCurrency()).isEqualTo(original.settlementCurrency());
        assertThat(copy.etd()).isEqualTo(original.etd());
        assertThat(copy.eta()).isEqualTo(original.eta());
        assertThat(copy.createdAt()).isEqualTo(original.createdAt());
        assertThat(copy.cargoReadyDate()).isEqualTo(original.cargoReadyDate());
        assertThat(copy.containerQty()).isEqualTo(original.containerQty());
        assertThat(copy.containerTypeCode()).isEqualTo(original.containerTypeCode());
        assertThat(copy.marksAndNos()).isEqualTo(original.marksAndNos());
        assertThat(copy.cargoDescription()).isEqualTo(original.cargoDescription());
        assertThat(copy.isDangerous()).isEqualTo(original.isDangerous());
        assertThat(copy.isOversized()).isEqualTo(original.isOversized());
        assertThat(copy.temperatureRange()).isEqualTo(original.temperatureRange());
        assertThat(copy.remark()).isEqualTo(original.remark());
        assertThat(copy.cancelReason()).isEqualTo(original.cancelReason());
        assertThat(copy.closeReason()).isEqualTo(original.closeReason());
        assertThat(copy.voidReason()).isEqualTo(original.voidReason());
        assertThat(copy.submittedAt()).isEqualTo(original.submittedAt());
        assertThat(copy.confirmedAt()).isEqualTo(original.confirmedAt());
        assertThat(copy.deliveredAt()).isEqualTo(original.deliveredAt());
        assertThat(copy.settledAt()).isEqualTo(original.settledAt());
        assertThat(copy.closedAt()).isEqualTo(original.closedAt());
        assertThat(copy.createdBy()).isEqualTo(original.createdBy());
        assertThat(copy.updatedBy()).isEqualTo(original.updatedBy());
        assertThat(copy.createdChannel()).isEqualTo(original.createdChannel());
        assertThat(copy.cargo()).isEqualTo(original.cargo());
        assertThat(copy.serviceItems()).isEqualTo(original.serviceItems());
        assertThat(copy.editable()).isEqualTo(original.editable());
        // --- 被替换的那一个 ---
        assertThat(copy.allowedNextStates()).isEqualTo(newStates);
    }

    /**
     * <b>哨兵测试</b> —— {@code OrderDetailView.withEditable} 同样是按<b>位置</b>
     * 复制 41 个组件。门户端靠它收窄 editable (4.8 起还要叠一道来源闸),
     * 一旦位置串了, 门户拿到的整张单字段错位 (单号 / 状态 / 时间戳全错),
     * 编译器查不出来。
     */
    @Test
    void withEditable_sentinel_keepsAllOther40Components() {
        OrderDetailView original = sentinelDetail();

        OrderDetailView copy = original.withEditable(false);

        // --- 41 个组件里除 editable 外的 40 个逐一等于原值 ---
        assertThat(copy.id()).isEqualTo(original.id());
        assertThat(copy.orderNo()).isEqualTo(original.orderNo());
        assertThat(copy.customerId()).isEqualTo(original.customerId());
        assertThat(copy.businessType()).isEqualTo(original.businessType());
        assertThat(copy.tradeDirection()).isEqualTo(original.tradeDirection());
        assertThat(copy.incoterms()).isEqualTo(original.incoterms());
        assertThat(copy.serviceType()).isEqualTo(original.serviceType());
        assertThat(copy.originAddress()).isEqualTo(original.originAddress());
        assertThat(copy.destAddress()).isEqualTo(original.destAddress());
        assertThat(copy.totalQty()).isEqualByComparingTo(original.totalQty());
        assertThat(copy.totalWeightKg()).isEqualByComparingTo(original.totalWeightKg());
        assertThat(copy.totalVolumeCbm()).isEqualByComparingTo(original.totalVolumeCbm());
        assertThat(copy.orderStatus()).isEqualTo(original.orderStatus());
        assertThat(copy.settlementCurrency()).isEqualTo(original.settlementCurrency());
        assertThat(copy.etd()).isEqualTo(original.etd());
        assertThat(copy.eta()).isEqualTo(original.eta());
        assertThat(copy.createdAt()).isEqualTo(original.createdAt());
        assertThat(copy.cargoReadyDate()).isEqualTo(original.cargoReadyDate());
        assertThat(copy.containerQty()).isEqualTo(original.containerQty());
        assertThat(copy.containerTypeCode()).isEqualTo(original.containerTypeCode());
        assertThat(copy.marksAndNos()).isEqualTo(original.marksAndNos());
        assertThat(copy.cargoDescription()).isEqualTo(original.cargoDescription());
        assertThat(copy.isDangerous()).isEqualTo(original.isDangerous());
        assertThat(copy.isOversized()).isEqualTo(original.isOversized());
        assertThat(copy.temperatureRange()).isEqualTo(original.temperatureRange());
        assertThat(copy.remark()).isEqualTo(original.remark());
        assertThat(copy.cancelReason()).isEqualTo(original.cancelReason());
        assertThat(copy.closeReason()).isEqualTo(original.closeReason());
        assertThat(copy.voidReason()).isEqualTo(original.voidReason());
        assertThat(copy.submittedAt()).isEqualTo(original.submittedAt());
        assertThat(copy.confirmedAt()).isEqualTo(original.confirmedAt());
        assertThat(copy.deliveredAt()).isEqualTo(original.deliveredAt());
        assertThat(copy.settledAt()).isEqualTo(original.settledAt());
        assertThat(copy.closedAt()).isEqualTo(original.closedAt());
        assertThat(copy.createdBy()).isEqualTo(original.createdBy());
        assertThat(copy.updatedBy()).isEqualTo(original.updatedBy());
        assertThat(copy.createdChannel()).isEqualTo(original.createdChannel());
        assertThat(copy.cargo()).isEqualTo(original.cargo());
        assertThat(copy.serviceItems()).isEqualTo(original.serviceItems());
        assertThat(copy.allowedNextStates()).isEqualTo(original.allowedNextStates());
        // --- 被替换的那一个 ---
        assertThat(copy.editable()).isFalse();
    }

    /**
     * {@code ServiceItemView.withoutInternalCost} —— 只置空 supplierId / costAmount,
     * 其余 12 个组件原样保留。
     */
    @Test
    void withoutInternalCost_nullsOnlySupplierIdAndCostAmount() {
        ServiceItemView item = new ServiceItemView(9001L, "OCEAN_FREIGHT", "海运费", "FREIGHT",
                "PER_CONTAINER", new BigDecimal("2"), new BigDecimal("1500.00"),
                new BigDecimal("3000.00"), "CNY", 77L, new BigDecimal("1200.00"), 1,
                "INTERNAL", "整柜");

        ServiceItemView stripped = item.withoutInternalCost();

        assertThat(stripped.supplierId()).isNull();
        assertThat(stripped.costAmount()).isNull();
        assertThat(stripped.id()).isEqualTo(item.id());
        assertThat(stripped.feeType()).isEqualTo(item.feeType());
        assertThat(stripped.feeName()).isEqualTo(item.feeName());
        assertThat(stripped.feeCategory()).isEqualTo(item.feeCategory());
        assertThat(stripped.calcBasis()).isEqualTo(item.calcBasis());
        assertThat(stripped.qty()).isEqualByComparingTo(item.qty());
        assertThat(stripped.unitPrice()).isEqualByComparingTo(item.unitPrice());
        assertThat(stripped.amount()).isEqualByComparingTo(item.amount());
        assertThat(stripped.currencyCode()).isEqualTo(item.currencyCode());
        assertThat(stripped.isMandatory()).isEqualTo(item.isMandatory());
        assertThat(stripped.source()).isEqualTo(item.source());
        assertThat(stripped.remark()).isEqualTo(item.remark());
    }

    // ------------------------------------------------------------ 写入侧 + 归属边界

    /** 建单时也必须抹掉内部成本 —— 客户不能写我方成本。 */
    @Test
    void create_stripsInternalCostFromSubmittedServiceItems() {
        when(orderService.createForCustomer(eq(CUSTOMER_ID), any()))
                .thenReturn(new OrderView(1L, "ORD-20261110-000002", CUSTOMER_ID,
                        "SEA", "IMPORT", "FOB", "DOOR_TO_DOOR",
                        "上海", "洛杉矶",
                        new BigDecimal("2"), new BigDecimal("1000.00"), new BigDecimal("5.00"),
                        "DRAFT", "CNY", LocalDate.of(2026, 1, 15), LocalDate.of(2026, 2, 16),
                        LocalDateTime.of(2026, 1, 10, 9, 0)));

        controller.create(portalRequest());

        ArgumentCaptor<CreateOrderRequest> captor = ArgumentCaptor.forClass(CreateOrderRequest.class);
        verify(orderService).createForCustomer(eq(CUSTOMER_ID), captor.capture());
        CreateOrderRequest sent = captor.getValue();
        assertThat(sent.customerId()).isEqualTo(CUSTOMER_ID);
        assertThat(sent.serviceItems()).hasSize(1);
        assertThat(sent.serviceItems().get(0).supplierId()).isNull();
        assertThat(sent.serviceItems().get(0).costAmount()).isNull();
        assertThat(sent.serviceItems().get(0).feeName()).isEqualTo("海运费");
        assertThat(sent.businessType()).isEqualTo("SEA");
    }

    /**
     * 写入侧的哨兵 —— qty / unitPrice / amount 是三个相邻的同类型 Double,
     * 按位置传参时串位编译器查不出来。这里用三个**互不相同**的值把位钉死:
     * 任何一个串到另一个位上, 断言就会红。
     */
    @Test
    @DisplayName("create: 服务项的 qty / unitPrice / amount 三个 Double 按位落库, 互不串位")
    void create_serviceItemDoubles_areNotShifted() {
        when(orderService.createForCustomer(eq(CUSTOMER_ID), any())).thenReturn(orderView());

        ServiceItemRequest item = new ServiceItemRequest(
                "OCEAN_FREIGHT", "海运费", "FREIGHT", "PER_SHIPMENT",
                2.0, 1500.0, 3000.0, "CNY",
                null, null, true, null);

        controller.create(portalRequestWithServiceItems(item));

        ArgumentCaptor<CreateOrderRequest> captor = ArgumentCaptor.forClass(CreateOrderRequest.class);
        verify(orderService).createForCustomer(eq(CUSTOMER_ID), captor.capture());
        ServiceItemRequest saved = captor.getValue().serviceItems().get(0);
        assertThat(saved.qty()).isEqualTo(2.0);
        assertThat(saved.unitPrice()).isEqualTo(1500.0);
        assertThat(saved.amount()).isEqualTo(3000.0);
    }

    /** 列表端点必须按门户身份里的 customerId 查, 而不是 body / query 里的任何东西。 */
    @Test
    void list_usesCustomerIdFromPortalContext() {
        PageResult<OrderView> page = PageResult.of(List.of(), 0L, 1L, 20L);
        when(orderService.pageByCustomer(CUSTOMER_ID, 1L, 20L, null, null)).thenReturn(page);

        controller.list(1L, 20L, null, null);

        verify(orderService).pageByCustomer(CUSTOMER_ID, 1L, 20L, null, null);
    }

    /**
     * 4.7 — 门户端支持按单号检索。
     *
     * <p>{@code orderNo} 必须**原样透传**给 service —— 后端拿它做 LIKE 模糊匹配。
     * 4.6 时这个参数压根不在端点签名里, 客户端传了会被 Spring **静默忽略**
     * (前端因此把单号搜索框关掉了)。
     */
    @Test
    @DisplayName("list: orderNo 透传给 service (按单号检索)")
    void list_passesOrderNoToService() {
        PageResult<OrderView> page = PageResult.of(List.of(), 0L, 1L, 20L);
        when(orderService.pageByCustomer(CUSTOMER_ID, 1L, 20L, null, "ORD-1")).thenReturn(page);

        controller.list(1L, 20L, null, "ORD-1");

        verify(orderService).pageByCustomer(CUSTOMER_ID, 1L, 20L, null, "ORD-1");
    }

    // ------------------------------------------------------------ 门户自助编辑 (4.7)

    /**
     * 门户编辑端点交给 service 的东西必须是「门户身份里的 customerId + 抹过内部成本的编辑请求」。
     *
     * <p>customerId 只能来自登录态 (body 里压根没有这个位置), 内部成本
     * ({@code supplierId} / {@code costAmount}) 与建单同一口径 —— 客户不能写入我方成本。
     */
    @Test
    @DisplayName("update: 交给 service 的是「门户身份里的 customerId + 抹过内部成本的编辑请求」")
    void update_passesPortalOwnedUpdateRequest() {
        when(orderService.updateOwned(eq(1L), eq(CUSTOMER_ID), any())).thenReturn(detailWithCost());

        controller.update(1L, portalRequest());

        ArgumentCaptor<UpdateOrderRequest> captor = ArgumentCaptor.forClass(UpdateOrderRequest.class);
        verify(orderService).updateOwned(eq(1L), eq(CUSTOMER_ID), captor.capture());
        UpdateOrderRequest req = captor.getValue();
        // 归属由服务端注入 —— 请求里压根没有 customerId 这个位置
        assertThat(req.businessType()).isEqualTo("SEA");
        assertThat(req.tradeDirection()).isEqualTo("IMPORT");
        assertThat(req.serviceItems()).hasSize(1);
        // 内部成本被抹掉 (写入侧, 与建单同一口径)
        assertThat(req.serviceItems().get(0).supplierId()).isNull();
        assertThat(req.serviceItems().get(0).costAmount()).isNull();
    }

    /**
     * DRAFT 且**门户自建**的单 editable=true —— 门户自助编辑要求「DRAFT **且门户自建**」
     * 两个条件 (状态闸 + 来源闸, 4.8 起)。这里的 fixture 是
     * {@code detailWithCost()} ⇒ {@code detailWithStatus("DRAFT", ...)}
     * ⇒ 建单来源 {@code CHANNEL_PORTAL} ⇒ 两个条件都满足。
     */
    @Test
    @DisplayName("update: DRAFT 且门户自建的单 editable=true (门户自助编辑要求「DRAFT 且门户自建」)")
    void update_draft_returnsEditableTrue() {
        when(orderService.updateOwned(eq(1L), eq(CUSTOMER_ID), any())).thenReturn(detailWithCost());

        OrderDetailView got = controller.update(1L, portalRequest()).getData();

        assertThat(got.editable()).isTrue();
    }

    /** PENDING_CONFIRM 的单 editable=false —— 客户不能自助改已提交的单。 */
    @Test
    @DisplayName("update: PENDING_CONFIRM 的单 editable=false (门户不能自助改已提交的单)")
    void update_pendingConfirm_returnsEditableFalse() {
        when(orderService.updateOwned(eq(1L), eq(CUSTOMER_ID), any()))
                .thenReturn(detailWithStatus("PENDING_CONFIRM", List.of("CONFIRMED", "CANCELLED")));

        OrderDetailView got = controller.update(1L, portalRequest()).getData();

        assertThat(got.editable()).isFalse();
    }

    // ------------------------------------------------------------ 门户自助编辑的来源闸 (4.8)

    /**
     * 4.8 — **我方代建的单, 门户端 editable=false**。
     *
     * <p>客户自助编辑会把我方填的供应商与成本额永久抹掉 (明细是「删旧行 + 插新行」,
     * 客户送不回成本字段) ⇒ 这类单客户改不了。
     *
     * <p>注意断的是**详情端点** —— 前端的详情页读的是 {@code GET /api/customer/freight-order/{id}}
     * 返回的 {@code editable}, 不是编辑接口的响应。
     */
    @Test
    @DisplayName("detail: 我方代建 (ADMIN) 的单 → editable=false")
    void detail_adminCreatedOrder_returnsEditableFalse() {
        when(orderService.getOwned(1L, CUSTOMER_ID)).thenReturn(
                detailWithStatusAndChannel("DRAFT", List.of("PENDING_CONFIRM", "CANCELLED"),
                        OrderConstants.CHANNEL_ADMIN));

        OrderDetailView got = controller.detail(1L).getData();

        assertThat(got.editable()).isFalse();
    }

    /** 门户自建的 DRAFT 单 ⇒ editable=true (来源闸不能误伤正路)。 */
    @Test
    @DisplayName("detail: 门户自建 (PORTAL) 的 DRAFT 单 → editable=true")
    void detail_portalCreatedDraft_returnsEditableTrue() {
        when(orderService.getOwned(1L, CUSTOMER_ID)).thenReturn(
                detailWithStatusAndChannel("DRAFT", List.of("PENDING_CONFIRM", "CANCELLED"),
                        OrderConstants.CHANNEL_PORTAL));

        OrderDetailView got = controller.detail(1L).getData();

        assertThat(got.editable()).isTrue();
    }

    /**
     * 4.8 — <b>建单来源为 null ⇒ editable=false</b> (读侧的「失败即安全」)。
     *
     * <p><b>为什么读侧也要锁这一条</b> —— 来源闸的判据必须写成
     * {@code CHANNEL_PORTAL.equals(...)} 而不是 {@code createdChannel().equals(CHANNEL_PORTAL)}:
     * 后者在来源为 null 时会 NPE ⇒ 走 catch-all 变成 HTTP 500,
     * 而不是安全的 {@code editable=false}。写侧已有这条性质的测试
     * ({@code OrderServiceImplTest.updateOwned_unknownChannel_throwsNotEditableAndWritesNothing}),
     * 读侧此前只有 ADMIN / PORTAL 两个取值, 没锁住 null 这一档。
     *
     * <p><b>生产上 channel 不会是 null</b> —— {@code t_order.created_channel} 是
     * {@code NOT NULL DEFAULT 'ADMIN'} (V45), 而这一列<b>没有 CHECK 约束</b>
     * ⇒ 种子库 / 人工改库能塞进词表外的乱值。null 这一档在库层面不可达,
     * 这里纯防御 —— 与写侧 {@code OrderServiceImpl.updateInternal} 对
     * {@code status == null} 的兜底同一性质: 不许把「来源未知」变成 HTTP 500。
     */
    @Test
    @DisplayName("detail: 建单来源为 null → editable=false (失败即安全, 不抛异常)")
    void detail_nullChannel_returnsEditableFalse() {
        when(orderService.getOwned(1L, CUSTOMER_ID)).thenReturn(
                detailWithStatusAndChannel("DRAFT", List.of("PENDING_CONFIRM", "CANCELLED"), null));

        OrderDetailView got = controller.detail(1L).getData();

        assertThat(got.editable()).isFalse();
    }

    /**
     * 4.8 — <b>状态为 null 一律按「不可编辑」处理</b>, 且**不抛异常**。
     *
     * <p><b>为什么这条重要</b> —— {@code List.of(...).contains(null)} 抛 NPE
     * ⇒ 走 catch-all 变成 HTTP 500, 而「这张单现在改不了」应当是 {@code editable=false}。
     * 写侧有对应的回归锁 ({@code OrderServiceImplTest.updateOwned_nullStatus_...}),
     * 读侧不能没有 —— 没有测试的防御分支会被下一个人当成多余的直接删掉。
     *
     * <p><b>顺带锁住 {@code portalNextStates(null)}</b> —— 它在同一个链上**更早**执行,
     * status 为 null 时会先在它那里 NPE ⇒ 光给 editable 加守卫没用。
     *
     * <p><b>建单来源给 PORTAL (不是 null)</b> —— 目的是让来源闸**放行**,
     * 从而单独验状态那一侧的 null 兜底 (来源闸的 null 那一档由
     * {@code detail_nullChannel_returnsEditableFalse} 验)。
     */
    @Test
    @DisplayName("detail: 状态为 null → editable=false (不抛 NPE)")
    void detail_nullStatus_returnsEditableFalse() {
        when(orderService.getOwned(1L, CUSTOMER_ID)).thenReturn(
                detailWithStatusAndChannel(null, List.of("PENDING_CONFIRM", "CANCELLED"),
                        OrderConstants.CHANNEL_PORTAL));

        OrderDetailView got = controller.detail(1L).getData();

        assertThat(got.editable()).isFalse();
        // 顺带锁住 portalNextStates 的 null 分支 —— 它返回**空 list**:
        // 若被改成返回非空 (例如误加 CONFIRMED), 下面这条断言立刻红。
        assertThat(got.allowedNextStates()).isEmpty();
    }

    // ------------------------------------------------------------ fixtures

    private static OrderDetailView detailWithCost() {
        // allowedNextStates 给「整张状态机的出边」 —— 门户侧必须把它收窄成
        // 「客户能触发的那一组」(见下面 allowedNextStates 收窄那几条用例)。
        return detailWithStatus("DRAFT", List.of("PENDING_CONFIRM", "CANCELLED", "VOID"));
    }

    /** 指定状态的详情 —— allowedNextStates 由参数给 (模拟 StateMachineEngine 的出边)。 */
    private static OrderDetailView detailWithStatus(String status, List<String> allowedNextStates) {
        // 门户自建的单 —— 建单来源 PORTAL (4.8 起门户视图的 editable 要求「DRAFT 且门户自建」)
        return detailWithStatusAndChannel(status, allowedNextStates, OrderConstants.CHANNEL_PORTAL);
    }

    /**
     * 同上, 但指定建单来源 —— ADMIN = 我方代建 (4.8)。
     *
     * <p><b>status 与 channel 两个形参都允许传 null</b> —— 那是**防御性档**, 不是笔误:
     * {@code portalEditable} 对 null 的 channel 按「来源未知 ⇒ 不放行」处理,
     * 对 null 的 status 按「不可编辑」处理; {@code portalNextStates(null)} 返回空 list。
     * 三处都不许变成 NPE ⇒ HTTP 500 (用例见 {@code detail_nullChannel_...} 与
     * {@code detail_nullStatus_...})。
     */
    private static OrderDetailView detailWithStatusAndChannel(String status, List<String> allowedNextStates,
                                                               String channel) {
        return new OrderDetailView(
                1L, "ORD-20261110-000001", CUSTOMER_ID,
                "SEA", "IMPORT", "FOB", "DOOR_TO_DOOR",
                "上海", "洛杉矶",
                new BigDecimal("2"), new BigDecimal("1000.00"), new BigDecimal("5.00"),
                status, "CNY",
                LocalDate.of(2026, 1, 15), LocalDate.of(2026, 2, 16),
                LocalDateTime.of(2026, 1, 10, 9, 0),
                LocalDate.of(2026, 1, 12), 1, "40HQ",
                "N/M", "钢材",
                0, 1, "常温",
                "门户自建单", null, null, null,
                null, null, null, null, null,
                7L, 7L,
                channel,
                List.of(new CargoView(5001L, "钢材", "STEEL", "7208", "STEEL_COIL",
                        new BigDecimal("2"), "卷", new BigDecimal("1000.00"),
                        new BigDecimal("980.00"), new BigDecimal("5.00"),
                        new BigDecimal("600.00"), new BigDecimal("200.00"), new BigDecimal("200.00"),
                        1, new BigDecimal("50000.00"), "CNY", "宝钢", "Q235B",
                        0, null, null, "卷装")),
                List.of(new ServiceItemView(9001L, "OCEAN_FREIGHT", "海运费", "FREIGHT",
                        "PER_CONTAINER", new BigDecimal("2"), new BigDecimal("1500.00"),
                        new BigDecimal("3000.00"), "CNY", 77L, new BigDecimal("1200.00"), 1,
                        "INTERNAL", "整柜")),
                allowedNextStates,
                // 管理端口径的可编辑标志 (DRAFT / PENDING_CONFIRM) —— 门户视图会再收窄成
                // 「DRAFT 且门户自建」(4.8 起多了来源闸)
                // ⚠️ 这行自己也要碰 status ⇒ status 为 null 时 List.of(...).contains(null) 会 NPE,
                // fixture 就先炸了, 根本测不到 controller 里的 null 守卫 ⇒ 这里显式挡 null。
                // (这个值只是起点 —— toPortalView 无条件用 withEditable(...) 覆盖它,
                //  所以改成 null-safe 不影响任何既有断言。)
                (status != null && OrderConstants.EDITABLE_STATES.contains(status)));
    }

    /**
     * 41 个组件各给一个<b>可区分</b>的哨兵值 —— 同类型的组件也用不同的值,
     * 这样「按位置传参写反」一定被下面的断言抓到。
     *
     * <p><b>注意</b>: 这些标签分两类, <b>两类都不能动</b> ——
     * <b>顶层标量</b>组件 (位置 1–37) 的字符串哨兵恰好与位置号一一对应
     * ({@code "S-02"} 在位置 2 … {@code "S-29"} 在位置 29; 唯一例外是
     * {@code createdChannel} 用 {@code "S-CH"}); 而<b>嵌套</b>的 {@code "S-NN"}
     * (cargo / serviceItems / allowedNextStates 列表内部的那些) 是<b>叶子值标签</b>,
     * 与组件位置<b>无关</b> —— 例如 {@code "S-37"} 与 {@code "S-38"} <b>都在</b>
     * {@code // 38 cargo} 那一行的 cargo 列表里。<b>不要</b>把它们「修正」成与位置对齐 ——
     * 一改就会出现重复值, 哨兵测试直接失效。
     */
    private static OrderDetailView sentinelDetail() {
        return new OrderDetailView(
                101L,                          // 1  id
                "S-02",                        // 2  orderNo
                103L,                          // 3  customerId
                "S-04",                        // 4  businessType
                "S-05",                        // 5  tradeDirection
                "S-06",                        // 6  incoterms
                "S-07",                        // 7  serviceType
                "S-08",                        // 8  originAddress
                "S-09",                        // 9  destAddress
                new BigDecimal("110.1"),       // 10 totalQty
                new BigDecimal("111.2"),       // 11 totalWeightKg
                new BigDecimal("112.3"),       // 12 totalVolumeCbm
                "S-13",                        // 13 orderStatus
                "S-14",                        // 14 settlementCurrency
                LocalDate.of(2026, 1, 15),     // 15 etd
                LocalDate.of(2026, 2, 16),     // 16 eta
                LocalDateTime.of(2026, 1, 15, 10, 30),   // 17 createdAt
                LocalDate.of(2026, 3, 17),     // 18 cargoReadyDate
                19,                            // 19 containerQty
                "S-20",                        // 20 containerTypeCode
                "S-21",                        // 21 marksAndNos
                "S-22",                        // 22 cargoDescription
                23,                            // 23 isDangerous
                24,                            // 24 isOversized
                "S-25",                        // 25 temperatureRange
                "S-26",                        // 26 remark
                "S-27",                        // 27 cancelReason
                "S-28",                        // 28 closeReason
                "S-29",                        // 29 voidReason
                LocalDateTime.of(2026, 1, 16, 11, 31),   // 30 submittedAt
                LocalDateTime.of(2026, 1, 17, 12, 32),   // 31 confirmedAt
                LocalDateTime.of(2026, 1, 18, 13, 33),   // 32 deliveredAt
                LocalDateTime.of(2026, 1, 19, 14, 34),   // 33 settledAt
                LocalDateTime.of(2026, 1, 20, 15, 35),   // 34 closedAt
                135L,                          // 35 createdBy
                136L,                          // 36 updatedBy
                "S-CH",                        // 37 createdChannel (4.8 新增)
                List.of(new CargoView(5001L, "S-37", "S-38", "S-39", "S-40",
                        new BigDecimal("41.1"), "S-42", new BigDecimal("43.3"),
                        new BigDecimal("44.4"), new BigDecimal("45.5"),
                        new BigDecimal("46.6"), new BigDecimal("47.7"), new BigDecimal("48.8"),
                        49, new BigDecimal("50.50"), "S-51", "S-52", "S-53",
                        54, "S-55", "S-56", "S-57")),   // 38 cargo
                List.of(new ServiceItemView(9001L, "S-58", "S-59", "S-60", "S-61",
                        new BigDecimal("62.2"), new BigDecimal("63.3"), new BigDecimal("64.4"),
                        "S-65", 66L, new BigDecimal("67.7"), 68, "S-69", "S-70")),  // 39 serviceItems
                List.of("S-71", "S-72"),       // 40 allowedNextStates
                true);                        // 41 editable
    }

    /** 建单端点的返回值 —— 内容对断言无影响, 只是一份合法的 OrderView。 */
    private static OrderView orderView() {
        return new OrderView(1L, "ORD-20261110-000002", CUSTOMER_ID,
                "SEA", "IMPORT", "FOB", "DOOR_TO_DOOR",
                "上海", "洛杉矶",
                new BigDecimal("2"), new BigDecimal("1000.00"), new BigDecimal("5.00"),
                "DRAFT", "CNY", LocalDate.of(2026, 1, 15), LocalDate.of(2026, 2, 16),
                LocalDateTime.of(2026, 1, 10, 9, 0));
    }

    /** 头部固定、只换服务项的门户建单请求 —— 给「写入侧按位传参」的哨兵用。 */
    private static PortalFreightOrderRequest portalRequestWithServiceItems(ServiceItemRequest item) {
        return new PortalFreightOrderRequest(
                "SEA", "IMPORT", "FOB", "DOOR_TO_DOOR",
                "上海", "洛杉矶",
                LocalDate.of(2026, 1, 12), LocalDate.of(2026, 1, 15), LocalDate.of(2026, 2, 16),
                1, "40HQ", "N/M", "钢材",
                true, "常温", "CNY", "门户自建单",
                List.of(new CargoRequest(
                        "钢材", "STEEL", "7208", "STEEL_COIL", 2.0, "卷",
                        1000.0, 980.0, 5.0, 600.0, 200.0, 200.0,
                        true, 50000.0, "CNY", "宝钢", "Q235B",
                        false, null, null, "卷装")),
                List.of(item));
    }

    private static PortalFreightOrderRequest portalRequest() {        return new PortalFreightOrderRequest(
                "SEA", "IMPORT", "FOB", "DOOR_TO_DOOR",
                "上海", "洛杉矶",
                LocalDate.of(2026, 1, 12), LocalDate.of(2026, 1, 15), LocalDate.of(2026, 2, 16),
                1, "40HQ", "N/M", "钢材",
                true, "常温", "CNY", "门户自建单",
                List.of(new CargoRequest(
                        "钢材", "STEEL", "7208", "STEEL_COIL", 2.0, "卷",
                        1000.0, 980.0, 5.0, 600.0, 200.0, 200.0,
                        true, 50000.0, "CNY", "宝钢", "Q235B",
                        false, null, null, "卷装")),
                List.of(new ServiceItemRequest(
                        "OCEAN_FREIGHT", "海运费", "FREIGHT", "PER_CONTAINER",
                        2.0, 1500.0, 3000.0, "CNY",
                        77L, 1200.0, true, "整柜")));
    }
}
