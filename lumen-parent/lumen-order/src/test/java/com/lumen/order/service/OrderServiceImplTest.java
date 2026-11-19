package com.lumen.order.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.order.OrderConstants;
import com.lumen.order.dto.CargoRequest;
import com.lumen.order.dto.CreateOrderRequest;
import com.lumen.order.dto.OrderDetailView;
import com.lumen.order.dto.ServiceItemRequest;
import com.lumen.order.dto.UpdateOrderRequest;
import com.lumen.order.entity.Order;
import com.lumen.order.entity.OrderCargo;
import com.lumen.order.entity.OrderServiceItem;
import com.lumen.order.error.OrderErrorCode;
import com.lumen.order.event.OrderStateChangedEvent;
import com.lumen.order.exception.OrderException;
import com.lumen.order.mapper.OrderCargoMapper;
import com.lumen.order.mapper.OrderMapper;
import com.lumen.order.mapper.OrderServiceItemMapper;
import com.lumen.order.service.impl.OrderServiceImpl;
import com.lumen.numbering.service.NumberGenerator;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * OrderServiceImpl 单元测试 (Iteration 4.6).
 *
 * <p>纯 Mockito, 不带 {@code @SpringBootTest} —— 与 {@code lumen-dispatch} / {@code lumen-customer}
 * 的既有做法一致 (它们一共 26 个测试文件全部无 {@code @SpringBootTest})。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("OrderServiceImpl 单元测试")
class OrderServiceImplTest {

    @Mock private OrderMapper orderMapper;
    @Mock private OrderCargoMapper cargoMapper;
    @Mock private OrderServiceItemMapper serviceItemMapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private StateMachineEngine stateMachineEngine;
    @Mock private EventBus eventBus;

    private OrderService service;

    /**
     * 把三个实体的 {@code TableInfo} 灌进 MP 的静态缓存。
     *
     * <p><b>为什么必须显式灌</b> —— {@code LambdaQueryWrapper} 拼条件时**立刻**要把
     * {@code Order::getOrderStatus} 这样的 lambda 解析成列名, 解析走的是
     * {@code LambdaUtils.getColumnMap(Order.class)} → {@code TableInfoHelper.getTableInfo(Order.class)};
     * 缓存里没有 {@code Order} 的 {@code TableInfo} 时 MP 抛
     * {@code MybatisPlusException("can not find lambda cache for this entity")}。
     * 生产环境这个缓存由 MyBatis 启动时建 mapper 填好, 单测里没有 Spring 容器,
     * 所以得自己按 {@code OrderEntityColumnMappingTest} 的同一套手法初始化。
     *
     * <p><b>三个实体都要灌</b> —— Task 4 起, 状态转换的守卫也会拼
     * {@code LambdaQueryWrapper<OrderCargo>} / {@code LambdaQueryWrapper<OrderServiceItem>}
     * (货物明细条数、服务项条数、服务项金额合计三处), 只灌 {@code Order} 不够。
     *
     * <p><b>不依赖测试类的执行顺序</b> —— {@code OrderEntityColumnMappingTest} 也会初始化同一个缓存,
     * 但那属于「碰巧跑在前面」, 换个 surefire 顺序就会炸; 这里显式做一次, 与顺序无关。
     */
    @BeforeAll
    static void initTableInfo() {
        initTableInfoOf(Order.class);
        initTableInfoOf(OrderCargo.class);
        initTableInfoOf(OrderServiceItem.class);
    }

    private static void initTableInfoOf(Class<?> entity) {
        MybatisConfiguration configuration = new MybatisConfiguration();
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(configuration, "");
        assistant.setCurrentNamespace(entity.getName());
        TableInfoHelper.initTableInfo(assistant, entity);
    }

    @BeforeEach
    void setUp() {
        service = new OrderServiceImpl(orderMapper, cargoMapper, serviceItemMapper, numberGenerator,
                stateMachineEngine, eventBus);
        lenient().when(numberGenerator.generate(OrderConstants.NUMBER_RULE_CODE))
                .thenReturn("ORD-20261110-000001");
        // Mockito 对 int 返回值的默认是 0 —— 而 0 行在业务上意味着「乐观锁冲突」,
        // 所以默认必须打 1, 否则每个走到 updateById 的用例都会撞 ORDER_CONFLICT。
        lenient().when(orderMapper.updateById(any(Order.class))).thenReturn(1);
        // 状态转换发事件时要用 TenantContext.require() 取租户 —— 没有值它抛 IllegalStateException。
        TenantContext.set(1L);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private CreateOrderRequest sampleRequest() {
        return requestWith(42L, "CNY", false);
    }

    /**
     * 造一个建单请求 —— {@code settlementCurrency} / {@code isOversized} 可传 null
     * (模拟「客户端没带这两个字段」的部分更新请求)。
     */
    private CreateOrderRequest requestWith(Long customerId, String settlementCurrency, Boolean isOversized) {
        return requestWith(customerId, settlementCurrency, isOversized, defaultCargo(), defaultServiceItems());
    }

    private CreateOrderRequest requestWith(Long customerId, String settlementCurrency, Boolean isOversized,
                                           List<CargoRequest> cargo, List<ServiceItemRequest> serviceItems) {
        return new CreateOrderRequest(
                customerId, "OCEAN_FCL", "EXPORT", "FOB", "D2D",
                "上海洋山港", "洛杉矶港",
                null, null, null,
                1, "40HQ",
                "MSKU1234567", "五金配件",
                isOversized, null,
                settlementCurrency, "测试委托单",
                cargo, serviceItems);
    }

    /**
     * 造一个**编辑**请求 —— 与 {@link #requestWith} 同款, 但**没有 customerId**。
     *
     * <p>4.7 起编辑端点的 body 类型是 {@code UpdateOrderRequest} —— 客户归属不是
     * 可编辑字段 (归属以库里原值为准), 所以这个类型里压根没有这个位置。
     */
    private UpdateOrderRequest updateRequest(String settlementCurrency, Boolean isOversized) {
        return updateRequest(settlementCurrency, isOversized, defaultCargo(), defaultServiceItems());
    }

    private UpdateOrderRequest updateRequest(String settlementCurrency, Boolean isOversized,
                                             List<CargoRequest> cargo, List<ServiceItemRequest> serviceItems) {
        return new UpdateOrderRequest(
                "OCEAN_FCL", "EXPORT", "FOB", "D2D",
                "上海洋山港", "洛杉矶港",
                null, null, null,
                1, "40HQ",
                "MSKU1234567", "五金配件",
                isOversized, null,
                settlementCurrency, "测试委托单",
                cargo, serviceItems);
    }

    private List<CargoRequest> defaultCargo() {
        return List.of(new CargoRequest("钢材", "STEEL", "7208", "CARTON", 10d, "CTN",
                1000d, 900d, 12.5d, 100d, 80d, 50d, true,
                5000d, "CNY", "ACME", "A1", false, null, null, null));
    }

    private List<ServiceItemRequest> defaultServiceItems() {
        return List.of(new ServiceItemRequest("OCEAN_FREIGHT", "海运费", "FREIGHT", "PER_CONTAINER",
                1d, 3000d, 3000d, "CNY", null, 2500d, false, null));
    }

    /** 库里已存在的委托单 —— DRAFT 态 (可编辑), 币种/超限标记由参数决定。 */
    private Order editableOrder(String settlementCurrency, int isOversized) {
        Order o = new Order();
        o.setId(100L);
        o.setOrderNo("ORD-20261110-000001");
        o.setOrderStatus(OrderConstants.STATUS_DRAFT);
        o.setCustomerId(42L);
        o.setSettlementCurrency(settlementCurrency);
        o.setIsOversized(isOversized);
        // version 必须有值 —— 库里读出来的实体一定带 version (新建行是 0)。
        // 少了它, 下面那条「版本接力」的链在单测里根本不会发生 (mapper 是 mock,
        // MP 的 OptimisticLockerInnerInterceptor 压根没跑)。
        o.setVersion(0);
        // 建单来源 —— 门户自建。
        // ⚠️ 这条**必须**加: 4.8 起门户编辑多了一道「来源闸」, 若这里的实体没有来源,
        // 门户侧的用例会因**来源闸**而变绿 (而不是因它真正要测的那道闸) —— 那是假绿。
        o.setCreatedChannel(OrderConstants.CHANNEL_PORTAL);
        return o;
    }

    /**
     * 库里已存在的委托单 —— 指定状态 (状态转换用例用)。
     *
     * <p><b>version 必须有值</b> —— 从库里读出来的实体一定带 version (新建行是 0);
     * 少了它, 单测里 MP 的乐观锁那段 (OptimisticLockerInnerInterceptor) 压根不会发生
     * (mapper 是 mock, 拦截器没跑)。这里补上, 让测试实体与生产读出来的实体保持同构,
     * 也让 {@code applyTransition} 里「命中 0 行 = 版本不匹配」的判定在单测里有意义。
     */
    private Order existingOrder(String status) {
        Order o = new Order();
        o.setId(100L);
        o.setOrderNo("ORD-20261110-000001");
        o.setOrderStatus(status);
        o.setCustomerId(42L);
        // 头部 4 个枚举在 V42 里都是 NOT NULL —— 从库里读出来的实体一定带着它们
        o.setBusinessType(OrderConstants.BT_OCEAN_FCL);
        o.setTradeDirection(OrderConstants.TD_EXPORT);
        o.setIncoterms("FOB");
        o.setServiceType(OrderConstants.ST_D2D);
        o.setSettlementCurrency("CNY");
        o.setVersion(0);
        return o;
    }

    // ------------------------------------------------------------ 建单

    @Test
    @DisplayName("create: 生成委托单号 + 落草稿态 + 明细聚合回写主表")
    void create_generatesNoAndAggregates() {
        // insert 那一刻的快照 —— 必须当场取值: 同一个 Order 实例随后会被 replaceChildren
        // 改写聚合值, 事后用 captor 抓到的会是「被改过」的实例 (原来的假绿就出在这儿)。
        AtomicReference<BigDecimal> totalQtyAtInsert = new AtomicReference<>();
        when(orderMapper.insert(any(Order.class))).thenAnswer(inv -> {
            Order o = inv.getArgument(0);
            o.setId(100L);
            // 模拟 MyMetaObjectHandler.insertFill 填的 version=0 (单测 mock 掉了真实插入)
            o.setVersion(0);
            totalQtyAtInsert.set(o.getTotalQty());
            return 1;
        });
        when(cargoMapper.insert(any(OrderCargo.class))).thenReturn(1);
        when(serviceItemMapper.insert(any(OrderServiceItem.class))).thenReturn(1);

        var view = service.create(sampleRequest());

        assertThat(view.orderNo()).isEqualTo("ORD-20261110-000001");
        assertThat(view.orderStatus()).isEqualTo(OrderConstants.STATUS_DRAFT);
        assertThat(view.customerId()).isEqualTo(42L);

        // insert 时点上聚合值还没算出来 —— 聚合是 replaceChildren 之后才回写的
        assertThat(totalQtyAtInsert.get()).isNull();

        // 聚合回写确实发生了: 那条 UPDATE 带着算好的聚合值 (删掉它, 这条断言立刻红)
        verify(orderMapper).updateById(argThat((Order o) ->
                o.getTotalQty() != null
                        && o.getTotalQty().compareTo(new BigDecimal("10.000")) == 0
                        && o.getTotalWeightKg() != null
                        && o.getTotalWeightKg().compareTo(new BigDecimal("1000.000")) == 0
                        && o.getTotalVolumeCbm() != null
                        && o.getTotalVolumeCbm().compareTo(new BigDecimal("12.500")) == 0
                        && o.getIsDangerous() != null && o.getIsDangerous() == 0));
    }

    @Test
    @DisplayName("create: 聚合回写那条 UPDATE 带 version (受乐观锁保护)")
    void create_aggregateUpdateCarriesVersion() {
        when(orderMapper.insert(any(Order.class))).thenAnswer(inv -> {
            Order o = inv.getArgument(0);
            o.setId(100L);
            o.setVersion(0);   // insertFill 填的值
            return 1;
        });
        when(cargoMapper.insert(any(OrderCargo.class))).thenReturn(1);
        when(serviceItemMapper.insert(any(OrderServiceItem.class))).thenReturn(1);

        service.create(sampleRequest());

        verify(orderMapper).updateById(argThat((Order o) -> o.getVersion() != null && o.getVersion() == 0));
    }

    @Test
    @DisplayName("create: 货物明细为空 → OrderException(CARGO_EMPTY)")
    void create_emptyCargo_throws() {
        CreateOrderRequest req = requestWith(42L, "CNY", false, List.of(), defaultServiceItems());

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOf(OrderException.class)
                .extracting(e -> ((OrderException) e).getErrorCode())
                .isEqualTo(OrderErrorCode.CARGO_EMPTY);
        verify(orderMapper, never()).insert(any(Order.class));
    }

    @Test
    @DisplayName("create: 服务项为空 → OrderException(SERVICE_ITEM_EMPTY)")
    void create_emptyServiceItems_throws() {
        CreateOrderRequest req = requestWith(42L, "CNY", false, defaultCargo(), List.of());

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOf(OrderException.class)
                .extracting(e -> ((OrderException) e).getErrorCode())
                .isEqualTo(OrderErrorCode.SERVICE_ITEM_EMPTY);
    }

    // ------------------------------------------------------------ 受控词表 (枚举校验)

    @Test
    @DisplayName("create: businessType 不在受控词表内 → ENUM_VALUE_INVALID, 且一行都不写库")
    void create_invalidBusinessType_throws() {
        CreateOrderRequest req = new CreateOrderRequest(
                42L, "XXX", "EXPORT", "FOB", "D2D", null, null, null, null, null,
                null, null, null, null, false, null, "CNY", null,
                defaultCargo(), defaultServiceItems());

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOf(OrderException.class)
                .extracting(e -> ((OrderException) e).getErrorCode())
                .isEqualTo(OrderErrorCode.ENUM_VALUE_INVALID);
        verify(orderMapper, never()).insert(any(Order.class));
    }

    @Test
    @DisplayName("create: 服务项 calcBasis 非法 → ENUM_VALUE_INVALID")
    void create_invalidCalcBasis_throws() {
        List<ServiceItemRequest> items = List.of(
                new ServiceItemRequest("OCEAN_FREIGHT", "海运费", "FREIGHT", "XXX",
                        1d, 3000d, 3000d, "CNY", null, 2500d, false, null));
        CreateOrderRequest req = requestWith(42L, "CNY", false, defaultCargo(), items);

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOf(OrderException.class)
                .extracting(e -> ((OrderException) e).getErrorCode())
                .isEqualTo(OrderErrorCode.ENUM_VALUE_INVALID);
        verify(orderMapper, never()).insert(any(Order.class));
    }

    @Test
    @DisplayName("create: feeCategory 为 null (可空列) → 放行")
    void create_nullFeeCategory_passes() {
        List<ServiceItemRequest> items = List.of(
                new ServiceItemRequest("OCEAN_FREIGHT", "海运费", null, "PER_CONTAINER",
                        1d, 3000d, 3000d, "CNY", null, 2500d, false, null));
        CreateOrderRequest req = requestWith(42L, "CNY", false, defaultCargo(), items);

        when(orderMapper.insert(any(Order.class))).thenAnswer(inv -> {
            Order o = inv.getArgument(0);
            o.setId(100L);
            o.setVersion(0);
            return 1;
        });
        when(cargoMapper.insert(any(OrderCargo.class))).thenReturn(1);
        when(serviceItemMapper.insert(any(OrderServiceItem.class))).thenReturn(1);

        assertThat(service.create(req).orderNo()).isEqualTo("ORD-20261110-000001");
    }

    @Test
    @DisplayName("create: feeCategory 不在受控词表内 → ENUM_VALUE_INVALID")
    void create_invalidFeeCategory_throws() {
        List<ServiceItemRequest> items = List.of(
                new ServiceItemRequest("OCEAN_FREIGHT", "海运费", "XXX", "PER_CONTAINER",
                        1d, 3000d, 3000d, "CNY", null, 2500d, false, null));
        CreateOrderRequest req = requestWith(42L, "CNY", false, defaultCargo(), items);

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOf(OrderException.class)
                .extracting(e -> ((OrderException) e).getErrorCode())
                .isEqualTo(OrderErrorCode.ENUM_VALUE_INVALID);
        verify(orderMapper, never()).insert(any(Order.class));
    }

    // ------------------------------------------------------------ 数值越界

    @Test
    @DisplayName("create: pkgQty=1e999 (Jackson 解析成 Infinity) → NUMERIC_OUT_OF_RANGE, 不是 500")
    void create_infinitePkgQty_throwsNumericOutOfRange() {
        List<CargoRequest> cargo = List.of(new CargoRequest("钢材", null, null, null, Double.POSITIVE_INFINITY,
                null, null, null, null, null, null, null, true, null, null, null, null, false, null, null, null));
        CreateOrderRequest req = requestWith(42L, "CNY", false, cargo, defaultServiceItems());

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOf(OrderException.class)
                .extracting(e -> ((OrderException) e).getErrorCode())
                .isEqualTo(OrderErrorCode.NUMERIC_OUT_OF_RANGE);
        // 数值预检在写库之前 —— 失败请求一行都不该碰数据库
        verify(orderMapper, never()).insert(any(Order.class));
    }

    @Test
    @DisplayName("create: pkgQty=1e15 (超出 DECIMAL(18,3)) → NUMERIC_OUT_OF_RANGE, 不是 MySQL 1264")
    void create_overflowPkgQty_throwsNumericOutOfRange() {
        List<CargoRequest> cargo = List.of(new CargoRequest("钢材", null, null, null, 1e15d,
                null, null, null, null, null, null, null, true, null, null, null, null, false, null, null, null));
        CreateOrderRequest req = requestWith(42L, "CNY", false, cargo, defaultServiceItems());

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOf(OrderException.class)
                .extracting(e -> ((OrderException) e).getErrorCode())
                .isEqualTo(OrderErrorCode.NUMERIC_OUT_OF_RANGE);
        verify(orderMapper, never()).insert(any(Order.class));
    }

    @Test
    @DisplayName("create: pkgQty=999999999999999.9 (DECIMAL(18,3) 边界内) → 正常落库")
    void create_boundaryPkgQty_passes() {
        // 注意: 理论边界 999999999999999.999 **写不进 double** —— DTO 的数值字段是 Double,
        // 最近的可表示 double 是 1.0E15 (已经越界), 所以这里用次大可表示值 999999999999999.9。
        List<CargoRequest> cargo = List.of(new CargoRequest("钢材", null, null, null, 999999999999999.9d,
                null, null, null, null, null, null, null, true, null, null, null, null, false, null, null, null));
        CreateOrderRequest req = requestWith(42L, "CNY", false, cargo, defaultServiceItems());

        when(orderMapper.insert(any(Order.class))).thenAnswer(inv -> {
            Order o = inv.getArgument(0);
            o.setId(100L);
            o.setVersion(0);
            return 1;
        });
        when(cargoMapper.insert(any(OrderCargo.class))).thenReturn(1);
        when(serviceItemMapper.insert(any(OrderServiceItem.class))).thenReturn(1);

        assertThat(service.create(req).orderNo()).isEqualTo("ORD-20261110-000001");
    }

    @Test
    @DisplayName("create: pkgQty 为负 → NUMERIC_OUT_OF_RANGE (service 层不只依赖 DTO 的 @PositiveOrZero)")
    void create_negativePkgQty_throwsNumericOutOfRange() {
        List<CargoRequest> cargo = List.of(new CargoRequest("钢材", null, null, null, -1d,
                null, null, null, null, null, null, null, true, null, null, null, null, false, null, null, null));
        CreateOrderRequest req = requestWith(42L, "CNY", false, cargo, defaultServiceItems());

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOf(OrderException.class)
                .extracting(e -> ((OrderException) e).getErrorCode())
                .isEqualTo(OrderErrorCode.NUMERIC_OUT_OF_RANGE);
        verify(orderMapper, never()).insert(any(Order.class));
    }

    @Test
    @DisplayName("create: 两行 pkgQty 相加超出 DECIMAL(18,3) → NUMERIC_OUT_OF_RANGE, 明细一行都不写")
    void create_aggregateOverflow_throwsBeforeAnyInsert() {
        // 单行都合法 (999999999999999.9 < 999999999999999.999), 但两行相加就超了 ——
        // 聚合合计本身也是 DECIMAL(18,3), 撑爆要在动数据库之前就发现。
        CargoRequest row = new CargoRequest("钢材", null, null, null, 999999999999999.9d,
                null, null, null, null, null, null, null, true, null, null, null, null, false, null, null, null);
        CreateOrderRequest req = requestWith(42L, "CNY", false, List.of(row, row), defaultServiceItems());

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOf(OrderException.class)
                .extracting(e -> ((OrderException) e).getErrorCode())
                .isEqualTo(OrderErrorCode.NUMERIC_OUT_OF_RANGE);
        verify(orderMapper, never()).insert(any(Order.class));
        verify(cargoMapper, never()).insert(any(OrderCargo.class));
        verify(cargoMapper, never()).delete(any(LambdaQueryWrapper.class));
    }

    // ------------------------------------------------------------ 查询

    @Test
    @DisplayName("get: 委托单不存在 → OrderException(ORDER_NOT_FOUND)")
    void get_missing_throws() {
        when(orderMapper.selectById(999L)).thenReturn(null);

        assertThatThrownBy(() -> service.get(999L))
                .isInstanceOf(OrderException.class)
                .extracting(e -> ((OrderException) e).getErrorCode())
                .isEqualTo(OrderErrorCode.ORDER_NOT_FOUND);
    }

    @Test
    @DisplayName("get: 返回详情 + 明细 + 服务项")
    void get_returnsDetailWithChildren() {
        Order o = new Order();
        o.setId(100L);
        o.setOrderNo("ORD-20261110-000001");
        o.setOrderStatus(OrderConstants.STATUS_DRAFT);
        o.setCustomerId(42L);
        when(orderMapper.selectById(100L)).thenReturn(o);

        OrderCargo c = new OrderCargo();
        c.setId(1L); c.setOrderId(100L); c.setCargoNameCn("钢材"); c.setPkgQty(BigDecimal.TEN);
        when(cargoMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(c));

        OrderServiceItem s = new OrderServiceItem();
        s.setId(2L); s.setOrderId(100L); s.setFeeName("海运费"); s.setAmount(BigDecimal.valueOf(3000));
        when(serviceItemMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(s));

        OrderDetailView view = service.get(100L);

        assertThat(view.orderNo()).isEqualTo("ORD-20261110-000001");
        assertThat(view.cargo()).hasSize(1);
        assertThat(view.serviceItems()).hasSize(1);
    }

    @Test
    @DisplayName("getOwned: customerId 为 null → CUSTOMER_NOT_FOUND, 不是 NPE 500")
    void getOwned_nullCustomerId_throws() {
        assertThatThrownBy(() -> service.getOwned(100L, null))
                .isInstanceOf(OrderException.class)
                .extracting(e -> ((OrderException) e).getErrorCode())
                .isEqualTo(OrderErrorCode.CUSTOMER_NOT_FOUND);
    }

    // ------------------------------------------------------------ 编辑路径

    @Test
    @DisplayName("update: 请求不带 settlementCurrency / isOversized → 保留库里的原值")
    void update_omittingCurrencyAndOversizedKeepsDbValues() {
        Order o = editableOrder("USD", 1);
        when(orderMapper.selectById(100L)).thenReturn(o);
        when(cargoMapper.insert(any(OrderCargo.class))).thenReturn(1);
        when(serviceItemMapper.insert(any(OrderServiceItem.class))).thenReturn(1);

        service.update(100L, updateRequest(null, null));

        // 两次 updateById: 头部更新 + 明细聚合回写
        ArgumentCaptor<Order> captor = ArgumentCaptor.forClass(Order.class);
        verify(orderMapper, times(2)).updateById(captor.capture());
        Order headerUpdate = captor.getAllValues().get(0);
        assertThat(headerUpdate.getSettlementCurrency()).isEqualTo("USD");
        assertThat(headerUpdate.getIsOversized()).isEqualTo(1);

        // 聚合回写那条 UPDATE 只带 4 个聚合列 —— 两列是 null, 不进 SET, 不会把原值冲掉
        Order aggUpdate = captor.getAllValues().get(1);
        assertThat(aggUpdate.getSettlementCurrency()).isNull();
        assertThat(aggUpdate.getIsOversized()).isNull();
    }

    @Test
    @DisplayName("update: 请求带 isOversized=false → 落 0 (取消超限标记)")
    void update_withOversizedFalseClearsFlag() {
        Order o = editableOrder("USD", 1);
        when(orderMapper.selectById(100L)).thenReturn(o);
        when(cargoMapper.insert(any(OrderCargo.class))).thenReturn(1);
        when(serviceItemMapper.insert(any(OrderServiceItem.class))).thenReturn(1);

        service.update(100L, updateRequest(null, false));

        ArgumentCaptor<Order> captor = ArgumentCaptor.forClass(Order.class);
        verify(orderMapper, times(2)).updateById(captor.capture());
        Order headerUpdate = captor.getAllValues().get(0);
        assertThat(headerUpdate.getIsOversized()).isZero();
        // 没带币种 → 币种不动
        assertThat(headerUpdate.getSettlementCurrency()).isEqualTo("USD");
    }

    @Test
    @DisplayName("update: 请求带 settlementCurrency=USD → 落 USD")
    void update_withCurrencyOverwritesDbValue() {
        Order o = editableOrder("CNY", 0);
        when(orderMapper.selectById(100L)).thenReturn(o);
        when(cargoMapper.insert(any(OrderCargo.class))).thenReturn(1);
        when(serviceItemMapper.insert(any(OrderServiceItem.class))).thenReturn(1);

        service.update(100L, updateRequest("USD", null));

        ArgumentCaptor<Order> captor = ArgumentCaptor.forClass(Order.class);
        verify(orderMapper, times(2)).updateById(captor.capture());
        Order headerUpdate = captor.getAllValues().get(0);
        assertThat(headerUpdate.getSettlementCurrency()).isEqualTo("USD");
        // 没带超限标记 → 标记不动
        assertThat(headerUpdate.getIsOversized()).isZero();
    }

    /**
     * 编辑请求的类型层面就**没有** {@code customerId} —— 客户归属不是可编辑字段。
     *
     * <p>4.6 之前编辑端点沿用 {@code CreateOrderRequest}, 那个类型带 {@code @NotNull Long customerId}:
     * 不传 → 400, 而 {@code OrderServiceImpl.update} 又一律忽略它 —— 契约自相矛盾。
     * 4.7 拆出 {@code UpdateOrderRequest} 之后, 「body 里带不带 customerId」这个选择
     * 在**类型层面**就没有了, 调用方无从表达错的东西。
     */
    @Test
    @DisplayName("update: 编辑请求的类型里没有 customerId —— 客户归属不是可编辑字段")
    void update_requestTypeCarriesNoCustomerId() {
        assertThat(Arrays.stream(UpdateOrderRequest.class.getRecordComponents())
                .map(RecordComponent::getName))
                .as("客户归属是服务的属性, 编辑请求的类型层面就不该有 customerId")
                .doesNotContain("customerId");
    }

    /**
     * 编辑**不改变**客户归属 —— 以库里原值为准。
     *
     * <p>4.7 之前这条意图由「body 里带 customerId=999」那条用例守着; 那个字段
     * 从请求类型里消失后, 用例随之消失 —— 但意图必须留着, 由这条守住。
     */
    @Test
    @DisplayName("update: 编辑不改变客户归属 (以库里原值为准)")
    void update_keepsOriginalOwner() {
        Order o = editableOrder("CNY", 0);
        when(orderMapper.selectById(100L)).thenReturn(o);
        when(cargoMapper.insert(any(OrderCargo.class))).thenReturn(1);
        when(serviceItemMapper.insert(any(OrderServiceItem.class))).thenReturn(1);

        service.update(100L, updateRequest(null, null));

        ArgumentCaptor<Order> captor = ArgumentCaptor.forClass(Order.class);
        verify(orderMapper, times(2)).updateById(captor.capture());
        assertThat(captor.getAllValues().get(0).getCustomerId()).isEqualTo(42L);
    }

    /**
     * 19 个字段的**位置式**转换必须有测试守住。
     *
     * <p>{@code OrderServiceImpl.update} 把 {@code UpdateOrderRequest} 的 19 个组件
     * 按位置塞进 {@code CreateOrderRequest} 的构造器 —— 任一 record 的组件顺序被调整,
     * 编译照过、行为静默改变 (写错列)。这条用例给 19 个字段各一个**可区分**的值,
     * 再逐字段断言写库结果: 任何位置错位都会红。
     *
     * <p><b>字段最终落到哪里 (读 applyHeader / applyUpdateOverrides / replaceChildren 得到的事实)</b>:
     * <ul>
     *   <li>进 {@code Order} 头的 15 个: businessType / tradeDirection / incoterms /
     *       serviceType / originAddress / destAddress / cargoReadyDate / etd / eta /
     *       containerQty / containerTypeCode / marksAndNos / cargoDescription /
     *       temperatureRange / remark —— 由 {@code applyHeader} 逐个 setter;</li>
     *   <li>进 {@code Order} 头的另 2 个: settlementCurrency / isOversized ——
     *       由 {@code applyUpdateOverrides} 处理, 且是「null 不写、保留库中原值」的口径
     *       (所以这条用例给的是非 null 值, 不去踩「保留原值」那条分支);</li>
     *   <li>进 {@code t_order_cargo} 行的: {@code cargo} 列表整个 -&gt;
     *       {@code cargoMapper.insert};</li>
     *   <li>进 {@code t_order_service_item} 行的: {@code serviceItems} 列表整个 -&gt;
     *       {@code serviceItemMapper.insert}。</li>
     * </ul>
     *
     * <p><b>断言必须落在第 0 次 {@code updateById} 上</b> —— 一次编辑发两条 UPDATE:
     * 第 0 次是头部 UPDATE (带全部头部字段), 第 1 次是 {@code replaceChildren} 里的
     * 聚合回写 (那个实体只带 id + 4 个聚合列 + version, 头部字段全是 null)。
     */
    @Test
    @DisplayName("update: 19 个字段逐个落位 —— 位置式转换错一位就红")
    void update_allNineteenFieldsLandOnRightColumns() {
        // 库里的原值刻意与请求值不同 —— 这样「压根没写进去」与「写成了别的字段的值」
        // 都能被断言抓到。库里: settlementCurrency=USD / isOversized=1;
        // 请求: settlementCurrency=EUR / isOversized=false (落 0)。
        Order o = editableOrder("USD", 1);
        when(orderMapper.selectById(100L)).thenReturn(o);
        when(cargoMapper.insert(any(OrderCargo.class))).thenReturn(1);
        when(serviceItemMapper.insert(any(OrderServiceItem.class))).thenReturn(1);

        // cargo 行: 21 个组件各给一个可区分的值 (数量/尺寸/金额列按 DECIMAL 的 scale 落库)
        CargoRequest cargoRow = new CargoRequest(
                "货物中文名", "CARGO-EN", "HS-001", "PKG-TYPE", 11d, "UNIT-A",
                12d, 13d, 14d, 15d, 16d, 17d, true,
                18d, "CNY", "BRAND-X", "MODEL-Y", true, "UN-1", "DC-2", "货物备注");
        // serviceItem 行: 12 个组件各给一个可区分的值
        ServiceItemRequest itemRow = new ServiceItemRequest(
                "AIR_FREIGHT", "费用名称", "FREIGHT", "PER_KG",
                21d, 22d, 23d, "USD", 99L, 24d, true, "服务项备注");

        UpdateOrderRequest req = new UpdateOrderRequest(
                "AIR",                        // businessType
                "IMPORT",                     // tradeDirection
                "CIF",                        // incoterms
                "P2P",                        // serviceType
                "起运地址-11",                 // originAddress
                "目的地址-22",                 // destAddress
                LocalDate.of(2026, 1, 1),     // cargoReadyDate
                LocalDate.of(2026, 2, 2),     // etd
                LocalDate.of(2026, 3, 3),     // eta
                7,                            // containerQty
                "20GP",                       // containerTypeCode
                "唛头-44",                     // marksAndNos
                "货物描述-55",                 // cargoDescription
                false,                        // isOversized (库里是 1, 这里落 0)
                "TEMP-66",                    // temperatureRange
                "EUR",                        // settlementCurrency (库里是 USD)
                "备注-77",                     // remark
                List.of(cargoRow), List.of(itemRow));

        service.update(100L, req);

        // ---- 头部 UPDATE = 第 0 次 updateById ----
        ArgumentCaptor<Order> orderCaptor = ArgumentCaptor.forClass(Order.class);
        // 一次编辑发两条 UPDATE (头部 + replaceChildren 的聚合回写, 见本方法的 javadoc) ——
        // 将来实现加第三条 UPDATE 或把聚合回写改异步, 这里会以 Mockito 的方式红。
        // 真红的时候, Mockito 的失败信息会把实际发生的调用点逐个列出来
        // (这里是 OrderServiceImpl.update 与 OrderServiceImpl.replaceChildren);
        // description(...) 的这段说明会出现在 MockitoAssertionError 消息的**第一行**
        // (实测: 把 times(2) 改成 times(3) 后, surefire 报告的 .txt 第一行就是它 ——
        //  要 grep 报告文件, 别在 GBK 控制台上 grep 中文, 那是假阴性)。
        verify(orderMapper, times(2).description("编辑路径发两条 UPDATE: 头部 + replaceChildren 的聚合回写"))
                .updateById(orderCaptor.capture());
        Order header = orderCaptor.getAllValues().get(0);

        assertThat(header.getBusinessType()).isEqualTo("AIR");
        assertThat(header.getTradeDirection()).isEqualTo("IMPORT");
        assertThat(header.getIncoterms()).isEqualTo("CIF");
        assertThat(header.getServiceType()).isEqualTo("P2P");
        assertThat(header.getOriginAddress()).isEqualTo("起运地址-11");
        assertThat(header.getDestAddress()).isEqualTo("目的地址-22");
        assertThat(header.getCargoReadyDate()).isEqualTo(LocalDate.of(2026, 1, 1));
        assertThat(header.getEtd()).isEqualTo(LocalDate.of(2026, 2, 2));
        assertThat(header.getEta()).isEqualTo(LocalDate.of(2026, 3, 3));
        assertThat(header.getContainerQty()).isEqualTo(7);
        assertThat(header.getContainerTypeCode()).isEqualTo("20GP");
        assertThat(header.getMarksAndNos()).isEqualTo("唛头-44");
        assertThat(header.getCargoDescription()).isEqualTo("货物描述-55");
        assertThat(header.getTemperatureRange()).isEqualTo("TEMP-66");
        assertThat(header.getRemark()).isEqualTo("备注-77");
        // 这两个由 applyUpdateOverrides 写 —— 请求给了非 null 值, 所以不再是「保留原值」
        assertThat(header.getSettlementCurrency()).isEqualTo("EUR");
        assertThat(header.getIsOversized()).isZero();
        // 归属不是可编辑字段 —— 库里原值 42 原地不动。
        // 真正让它不变的是 applyHeader 压根不写 customerId (UpdateOrderRequest 里也没有这个字段);
        // asCreate 里那个 order.getCustomerId() 在编辑路径上无人消费 —— 这条断言锁的就是前者。
        assertThat(header.getCustomerId()).isEqualTo(42L);

        // ---- cargo 集合 -> t_order_cargo 行 ----
        ArgumentCaptor<OrderCargo> cargoCaptor = ArgumentCaptor.forClass(OrderCargo.class);
        verify(cargoMapper, times(1)).insert(cargoCaptor.capture());
        OrderCargo cargo = cargoCaptor.getValue();
        assertThat(cargo.getOrderId()).isEqualTo(100L);
        assertThat(cargo.getCargoNameCn()).isEqualTo("货物中文名");
        assertThat(cargo.getCargoNameEn()).isEqualTo("CARGO-EN");
        assertThat(cargo.getHsCode()).isEqualTo("HS-001");
        assertThat(cargo.getPkgType()).isEqualTo("PKG-TYPE");
        assertThat(cargo.getPkgQty()).isEqualByComparingTo("11.000");
        assertThat(cargo.getUnit()).isEqualTo("UNIT-A");
        assertThat(cargo.getWeightKg()).isEqualByComparingTo("12.000");
        assertThat(cargo.getNetWeightKg()).isEqualByComparingTo("13.000");
        assertThat(cargo.getVolumeCbm()).isEqualByComparingTo("14.000");
        assertThat(cargo.getLengthCm()).isEqualByComparingTo("15.000");
        assertThat(cargo.getWidthCm()).isEqualByComparingTo("16.000");
        assertThat(cargo.getHeightCm()).isEqualByComparingTo("17.000");
        assertThat(cargo.getIsStackable()).isEqualTo(1);
        assertThat(cargo.getCargoValue()).isEqualByComparingTo("18.00");
        assertThat(cargo.getCurrencyCode()).isEqualTo("CNY");
        assertThat(cargo.getBrandName()).isEqualTo("BRAND-X");
        assertThat(cargo.getModel()).isEqualTo("MODEL-Y");
        assertThat(cargo.getIsDangerous()).isEqualTo(1);
        assertThat(cargo.getUnNo()).isEqualTo("UN-1");
        assertThat(cargo.getDangerClass()).isEqualTo("DC-2");
        assertThat(cargo.getRemark()).isEqualTo("货物备注");

        // ---- serviceItems 集合 -> t_order_service_item 行 ----
        ArgumentCaptor<OrderServiceItem> itemCaptor = ArgumentCaptor.forClass(OrderServiceItem.class);
        verify(serviceItemMapper, times(1)).insert(itemCaptor.capture());
        OrderServiceItem item = itemCaptor.getValue();
        assertThat(item.getOrderId()).isEqualTo(100L);
        assertThat(item.getFeeType()).isEqualTo("AIR_FREIGHT");
        assertThat(item.getFeeName()).isEqualTo("费用名称");
        assertThat(item.getFeeCategory()).isEqualTo("FREIGHT");
        assertThat(item.getCalcBasis()).isEqualTo("PER_KG");
        assertThat(item.getQty()).isEqualByComparingTo("21.000");
        assertThat(item.getUnitPrice()).isEqualByComparingTo("22.0000");
        assertThat(item.getAmount()).isEqualByComparingTo("23.00");
        assertThat(item.getCurrencyCode()).isEqualTo("USD");
        assertThat(item.getSupplierId()).isEqualTo(99L);
        assertThat(item.getCostAmount()).isEqualByComparingTo("24.00");
        assertThat(item.getIsMandatory()).isEqualTo(1);
        assertThat(item.getSource()).isEqualTo(OrderConstants.SRC_MANUAL);
        assertThat(item.getRemark()).isEqualTo("服务项备注");
    }

    @Test
    @DisplayName("update: 头部 UPDATE 命中 0 行 (期间被别人改过) → ORDER_CONFLICT, 且明细一行都不动")
    void update_headerUpdateHitsZeroRows_throwsConflictAndKeepsChildren() {
        Order o = editableOrder("CNY", 0);
        when(orderMapper.selectById(100L)).thenReturn(o);
        when(orderMapper.updateById(any(Order.class))).thenReturn(0);

        assertThatThrownBy(() -> service.update(100L, updateRequest(null, null)))
                .isInstanceOf(OrderException.class)
                .extracting(e -> ((OrderException) e).getErrorCode())
                .isEqualTo(OrderErrorCode.ORDER_CONFLICT);

        // 冲突判定必须在明细软删/重插之前 —— 一行明细都不许动
        verify(cargoMapper, never()).delete(any(LambdaQueryWrapper.class));
        verify(serviceItemMapper, never()).delete(any(LambdaQueryWrapper.class));
        verify(cargoMapper, never()).insert(any(OrderCargo.class));
        verify(serviceItemMapper, never()).insert(any(OrderServiceItem.class));
    }

    @Test
    @DisplayName("update: 聚合回写那条 UPDATE 命中 0 行 → ORDER_CONFLICT")
    void update_aggregateWritebackHitsZeroRows_throwsConflict() {
        Order o = editableOrder("CNY", 0);
        when(orderMapper.selectById(100L)).thenReturn(o);
        when(cargoMapper.insert(any(OrderCargo.class))).thenReturn(1);
        when(serviceItemMapper.insert(any(OrderServiceItem.class))).thenReturn(1);
        // 第 1 次 updateById = 头部更新 (命中), 第 2 次 = 聚合回写 (命中 0 行 = 冲突)
        when(orderMapper.updateById(any(Order.class))).thenReturn(1, 0);

        assertThatThrownBy(() -> service.update(100L, updateRequest(null, null)))
                .isInstanceOf(OrderException.class)
                .extracting(e -> ((OrderException) e).getErrorCode())
                .isEqualTo(OrderErrorCode.ORDER_CONFLICT);
    }

    @Test
    @DisplayName("update: 数值越界 → NUMERIC_OUT_OF_RANGE, 主表与明细一行都不碰")
    void update_numericOutOfRange_throwsBeforeAnyWrite() {
        Order o = editableOrder("CNY", 0);
        when(orderMapper.selectById(100L)).thenReturn(o);

        // 拿服务项的 amount 开刀 (1e17 超 DECIMAL(18,2) 的上界 9999999999999999.99) ——
        // 这条**只有 requireNumerics 拦得住**: 货物侧只有 pkg_qty/weight_kg/volume_cbm 三个列
        // 参与聚合合计, 服务项的金额不参与, 所以这个用例锁的正是
        // 「update 路径上数值预检确实跑在写库之前」这一条。
        List<ServiceItemRequest> items = List.of(
                new ServiceItemRequest("OCEAN_FREIGHT", "海运费", "FREIGHT", "PER_CONTAINER",
                        1d, 3000d, 1e17d, "CNY", null, 2500d, false, null));

        assertThatThrownBy(() -> service.update(100L, updateRequest(null, null, defaultCargo(), items)))
                .isInstanceOf(OrderException.class)
                .extracting(e -> ((OrderException) e).getErrorCode())
                .isEqualTo(OrderErrorCode.NUMERIC_OUT_OF_RANGE);

        verify(orderMapper, never()).updateById(any(Order.class));
        verify(cargoMapper, never()).delete(any(LambdaQueryWrapper.class));
        verify(serviceItemMapper, never()).delete(any(LambdaQueryWrapper.class));
        verify(cargoMapper, never()).insert(any(OrderCargo.class));
    }

    @Test
    @DisplayName("update: 聚合回写带的是头部 UPDATE 顶上去的新版本 (v → v+1), 不是旧版本")
    void update_aggregateWritebackCarriesBumpedVersion() {
        Order o = editableOrder("CNY", 0);
        when(orderMapper.selectById(100L)).thenReturn(o);
        when(cargoMapper.insert(any(OrderCargo.class))).thenReturn(1);
        when(serviceItemMapper.insert(any(OrderServiceItem.class))).thenReturn(1);
        // 记下每条 UPDATE **发起时**看到的 version —— 事后看 captor 抓到的是同一个被改过的实例,
        // 看不出接力。模拟 MP 的 OptimisticLockerInnerInterceptor: 乐观锁命中后把新版本写回实体
        // (doOptimisticLocker 末行 versionField.set(et, updatedVersionVal), updated = old + 1)
        List<Integer> versionsSeen = new ArrayList<>();
        when(orderMapper.updateById(any(Order.class))).thenAnswer(inv -> {
            Order u = inv.getArgument(0);
            versionsSeen.add(u.getVersion());
            if (u.getVersion() != null) {
                u.setVersion(u.getVersion() + 1);
            }
            return 1;
        });

        service.update(100L, updateRequest(null, null));

        // 第 1 条 (头部) 用的是库里的旧版本 v=0;
        // 第 2 条 (聚合回写) 带的是**顶上去的新版本** v=1 ——
        // 写死成 0 的话这条立刻红, 而生产上那样会让「头部 UPDATE 已把库里版本顶到 1、
        // 聚合回写却拿 0 去 WHERE」→ 必冲突 409, 每次编辑都失败。
        assertThat(versionsSeen).containsExactly(0, 1);
    }

    @Test
    @DisplayName("create: customerId 为空 → CUSTOMER_NOT_FOUND (不能撞 MySQL 的 NOT NULL → 500)")
    void create_nullCustomerId_throwsCustomerNotFound() {
        assertThatThrownBy(() -> service.create(requestWith(null, "CNY", false)))
                .isInstanceOf(OrderException.class)
                .extracting(e -> ((OrderException) e).getErrorCode())
                .isEqualTo(OrderErrorCode.CUSTOMER_NOT_FOUND);
        verify(orderMapper, never()).insert(any(Order.class));
    }

    @Test
    @DisplayName("pageByCustomer: customerId 为空 → CUSTOMER_NOT_FOUND (不能静默返回空页)")
    void pageByCustomer_nullCustomerId_throwsCustomerNotFound() {
        assertThatThrownBy(() -> service.pageByCustomer(null, 1, 20, null, null))
                .isInstanceOf(OrderException.class)
                .extracting(e -> ((OrderException) e).getErrorCode())
                .isEqualTo(OrderErrorCode.CUSTOMER_NOT_FOUND);
        verify(orderMapper, never()).selectPage(any(), any());
    }

    /**
     * 4.7 — 门户端按单号检索: {@code orderNo} 走的是 **LIKE 模糊匹配**, 不是等值。
     *
     * <p>写法抄 {@code page_filtersAppliedToWrapper} —— mock {@code selectPage} 时
     * 用 {@code getTargetSql()} 把拼好的 SQL 片段取出来断言。
     *
     * <p><b>归属这条红线也由本用例守着</b> —— {@code pageByCustomer} 里
     * {@code page(current, size, status, customerId, orderNo, null)} 那一行是
     * customerId 的**唯一透传点**; 哪天有人把它误写成 {@code null} (customerId 漏传),
     * 全部测试照样绿, 而门户端会把**所有客户**的委托单返回给当前客户。
     * 所以这里必须同时断言 {@code customer_id = ?} 在 wrapper 里。
     */
    @Test
    @DisplayName("pageByCustomer: 传了 orderNo → 进 wrapper 的是 LIKE 不是 =, 且归属条件还在")
    void pageByCustomer_orderNo_usesLike() {
        AtomicReference<String> sqlRef = new AtomicReference<>();
        when(orderMapper.selectPage(ArgumentMatchers.<Page<Order>>any(), any())).thenAnswer(inv -> {
            Wrapper<Order> w = inv.getArgument(1);
            sqlRef.set(w.getTargetSql());
            Page<Order> p = inv.getArgument(0);
            p.setRecords(List.of());
            p.setTotal(0);
            return p;
        });

        service.pageByCustomer(42L, 1, 20, null, "ORD-2026");

        String sql = sqlRef.get();
        assertThat(sql).contains("order_no LIKE ?");
        assertThat(sql).doesNotContain("order_no = ?");
        // 客户归属必须**原样透传**进 wrapper —— 漏了就等于门户返回所有人的单
        assertThat(sql).contains("customer_id = ?");
        // 门户端只按 customerId + status + orderNo 过滤, 不按业务类型
        // (pageByCustomer 的第 6 个实参必须传 null)
        assertThat(sql).doesNotContain("business_type = ?");
    }

    @Test
    @DisplayName("update: 状态不在可编辑集合 → ORDER_NOT_EDITABLE, 且不碰明细")
    void update_notEditableState_throws() {
        Order o = editableOrder("CNY", 0);
        o.setOrderStatus(OrderConstants.STATUS_CONFIRMED);
        when(orderMapper.selectById(100L)).thenReturn(o);

        assertThatThrownBy(() -> service.update(100L, updateRequest(null, null)))
                .isInstanceOf(OrderException.class)
                .extracting(e -> ((OrderException) e).getErrorCode())
                .isEqualTo(OrderErrorCode.ORDER_NOT_EDITABLE);
        verify(cargoMapper, never()).delete(any(LambdaQueryWrapper.class));
    }

    // ------------------------------------------------------------ 门户端归属边界 (第 1 条)

    @Test
    @DisplayName("createForCustomer: body 里带 customerId=999 → 落库归属仍以方法入参 42 为准")
    void createForCustomer_bodyCustomerIdIgnored_insertUsesMethodArgument() {
        CreateOrderRequest req = requestWith(999L, "CNY", false);
        // 落库那一刻的归属 —— 必须当场取值: order 实例随后会被 replaceChildren 继续改动,
        // 事后用 captor 抓到的是同一个被改过的实例, 看不出当时的值。
        AtomicReference<Long> customerIdAtInsert = new AtomicReference<>();
        when(orderMapper.insert(any(Order.class))).thenAnswer(inv -> {
            Order o = inv.getArgument(0);
            o.setId(100L);
            o.setVersion(0);
            customerIdAtInsert.set(o.getCustomerId());
            return 1;
        });
        when(cargoMapper.insert(any(OrderCargo.class))).thenReturn(1);
        when(serviceItemMapper.insert(any(OrderServiceItem.class))).thenReturn(1);

        var view = service.createForCustomer(42L, req);

        // 落库的归属 = 方法入参 42, **不是** body 里的 999 ——
        // 这条一旦被「顺手简化」成优先取 request.customerId(), 门户就能替别的客户建单。
        assertThat(customerIdAtInsert.get()).isEqualTo(42L);
        assertThat(view.customerId()).isEqualTo(42L);
        // 请求对象本身没被改写 —— 999 还在请求里, 只是没被采纳
        assertThat(req.customerId()).isEqualTo(999L);
    }

    // ------------------------------------------------------------ 明细集合里的 null 元素 (第 2 条)

    @Test
    @DisplayName("create: cargo 里含 null 元素 → CARGO_EMPTY, 且一行都不写库")
    void create_cargoContainsNullElement_throwsAndDoesNotWrite() {
        // Arrays.asList 允许 null 元素 (List.of 不允许) —— 这里就是要模拟
        // 客户端传 "cargo":[null] 时 Jackson 原样放进 List 的结果
        List<CargoRequest> cargo = Arrays.asList(defaultCargo().get(0), null);
        CreateOrderRequest req = requestWith(42L, "CNY", false, cargo, defaultServiceItems());

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOf(OrderException.class)
                .extracting(e -> ((OrderException) e).getErrorCode())
                .isEqualTo(OrderErrorCode.CARGO_EMPTY);
        verify(orderMapper, never()).insert(any(Order.class));
        verify(cargoMapper, never()).insert(any(OrderCargo.class));
    }

    @Test
    @DisplayName("create: serviceItems 里含 null 元素 → SERVICE_ITEM_EMPTY, 且一行都不写库")
    void create_serviceItemsContainNullElement_throwsAndDoesNotWrite() {
        List<ServiceItemRequest> items = Arrays.asList(defaultServiceItems().get(0), null);
        CreateOrderRequest req = requestWith(42L, "CNY", false, defaultCargo(), items);

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOf(OrderException.class)
                .extracting(e -> ((OrderException) e).getErrorCode())
                .isEqualTo(OrderErrorCode.SERVICE_ITEM_EMPTY);
        verify(orderMapper, never()).insert(any(Order.class));
        verify(serviceItemMapper, never()).insert(any(OrderServiceItem.class));
    }

    @Test
    @DisplayName("update: cargo 里含 null 元素 → CARGO_EMPTY, 主表与明细一行都不动")
    void update_cargoContainsNullElement_throwsBeforeAnyWrite() {
        Order o = editableOrder("CNY", 0);
        when(orderMapper.selectById(100L)).thenReturn(o);
        List<CargoRequest> cargo = Arrays.asList(defaultCargo().get(0), null);

        assertThatThrownBy(() -> service.update(100L,
                updateRequest(null, null, cargo, defaultServiceItems())))
                .isInstanceOf(OrderException.class)
                .extracting(e -> ((OrderException) e).getErrorCode())
                .isEqualTo(OrderErrorCode.CARGO_EMPTY);

        // 入口那道闸在**写库之前** —— 主表一条 UPDATE 都不发, 明细也不碰
        verify(orderMapper, never()).updateById(any(Order.class));
        verify(cargoMapper, never()).delete(any(LambdaQueryWrapper.class));
        verify(cargoMapper, never()).insert(any(OrderCargo.class));
    }

    // ------------------------------------------------------------ 服务项 fee_name 非空 (第 4 条)

    @Test
    @DisplayName("create: 服务项 feeName 为 null → 业务异常, 主表与明细一行都不写")
    void create_nullFeeName_throwsAndDoesNotWrite() {
        List<ServiceItemRequest> items = List.of(new ServiceItemRequest(
                "OCEAN_FREIGHT", null, "FREIGHT", "PER_CONTAINER",
                1d, 3000d, 3000d, "CNY", null, 2500d, false, null));
        CreateOrderRequest req = requestWith(42L, "CNY", false, defaultCargo(), items);

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOf(OrderException.class)
                .extracting(e -> ((OrderException) e).getErrorCode())
                .isEqualTo(OrderErrorCode.SERVICE_ITEM_EMPTY);

        verify(orderMapper, never()).insert(any(Order.class));
        verify(cargoMapper, never()).insert(any(OrderCargo.class));
        verify(serviceItemMapper, never()).insert(any(OrderServiceItem.class));
    }

    @Test
    @DisplayName("create: 服务项 feeName 为空白串 → 业务异常, 主表与明细一行都不写")
    void create_blankFeeName_throwsAndDoesNotWrite() {
        List<ServiceItemRequest> items = List.of(new ServiceItemRequest(
                "OCEAN_FREIGHT", "   ", "FREIGHT", "PER_CONTAINER",
                1d, 3000d, 3000d, "CNY", null, 2500d, false, null));
        CreateOrderRequest req = requestWith(42L, "CNY", false, defaultCargo(), items);

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOf(OrderException.class)
                .extracting(e -> ((OrderException) e).getErrorCode())
                .isEqualTo(OrderErrorCode.SERVICE_ITEM_EMPTY);

        verify(orderMapper, never()).insert(any(Order.class));
        verify(cargoMapper, never()).insert(any(OrderCargo.class));
        verify(serviceItemMapper, never()).insert(any(OrderServiceItem.class));
    }

    // ------------------------------------------------------------ 分页 (第 3 条)

    @Test
    @DisplayName("page: size<=0 → 兜底 20, current<=0 → 归 1")
    void page_invalidPaging_fallsBackToDefaults() {
        AtomicReference<Page<Order>> pageRef = new AtomicReference<>();
        when(orderMapper.selectPage(ArgumentMatchers.<Page<Order>>any(), any())).thenAnswer(inv -> {
            Page<Order> p = inv.getArgument(0);
            p.setRecords(List.of());
            p.setTotal(0);
            pageRef.set(p);
            return p;
        });

        var result = service.page(0, 0, null, null, null, null);

        // 传给 selectPage 的 Page 对象 —— 当场取值 (mapper 是 mock, 没有真的分页)
        assertThat(pageRef.get().getCurrent()).isEqualTo(1L);
        assertThat(pageRef.get().getSize()).isEqualTo(20L);
        // 返回值口径一致
        assertThat(result.getPageNum()).isEqualTo(1L);
        assertThat(result.getPageSize()).isEqualTo(20L);
    }

    @Test
    @DisplayName("page: size=500 → 截到上限 200")
    void page_sizeAboveMax_capped() {
        AtomicReference<Page<Order>> pageRef = new AtomicReference<>();
        when(orderMapper.selectPage(ArgumentMatchers.<Page<Order>>any(), any())).thenAnswer(inv -> {
            Page<Order> p = inv.getArgument(0);
            p.setRecords(List.of());
            p.setTotal(0);
            pageRef.set(p);
            return p;
        });

        var result = service.page(2, 500, null, null, null, null);

        assertThat(pageRef.get().getCurrent()).isEqualTo(2L);
        assertThat(pageRef.get().getSize()).isEqualTo(200L);
        assertThat(result.getPageNum()).isEqualTo(2L);
        assertThat(result.getPageSize()).isEqualTo(200L);
    }

    @Test
    @DisplayName("page: 4 个过滤条件进 wrapper, orderNo 走 LIKE 不是 =")
    void page_filtersAppliedToWrapper() {
        AtomicReference<String> sqlRef = new AtomicReference<>();
        when(orderMapper.selectPage(ArgumentMatchers.<Page<Order>>any(), any())).thenAnswer(inv -> {
            // getTargetSql() 是 MP 3.5.7 的 Wrapper 接口方法 (3.3.1 起有),
            // 返回拼好的 SQL 片段, 占位符 #{...} 被替换成 ?
            Wrapper<Order> w = inv.getArgument(1);
            sqlRef.set(w.getTargetSql());
            Page<Order> p = inv.getArgument(0);
            p.setRecords(List.of());
            p.setTotal(0);
            return p;
        });

        service.page(1, 20, "DRAFT", 42L, "ORD-2026", "OCEAN_FCL");

        String sql = sqlRef.get();
        assertThat(sql).contains("order_status = ?");
        assertThat(sql).contains("customer_id = ?");
        assertThat(sql).contains("business_type = ?");
        // orderNo 是**模糊**匹配 —— 用 like 不是 eq
        assertThat(sql).contains("order_no LIKE ?");
        assertThat(sql).doesNotContain("order_no = ?");
    }

    @Test
    @DisplayName("page: 空白过滤条件与 null customerId 不进 wrapper")
    void page_blankFiltersIgnored() {
        AtomicReference<String> sqlRef = new AtomicReference<>();
        when(orderMapper.selectPage(ArgumentMatchers.<Page<Order>>any(), any())).thenAnswer(inv -> {
            Wrapper<Order> w = inv.getArgument(1);
            sqlRef.set(w.getTargetSql());
            Page<Order> p = inv.getArgument(0);
            p.setRecords(List.of());
            p.setTotal(0);
            return p;
        });

        service.page(1, 20, "  ", null, "", " ");

        String sql = sqlRef.get();
        assertThat(sql).doesNotContain("order_status = ?");
        assertThat(sql).doesNotContain("customer_id = ?");
        assertThat(sql).doesNotContain("business_type = ?");
        assertThat(sql).doesNotContain("order_no LIKE ?");
    }

    // ------------------------------------------------------------ 门户端归属不符 (第 3 条)

    @Test
    @DisplayName("getOwned: 单子属于别的客户 → ORDER_NOT_FOUND (不泄露「存在但不属于你」)")
    void getOwned_orderBelongsToAnotherCustomer_throwsOrderNotFound() {
        Order o = new Order();
        o.setId(100L);
        o.setOrderNo("ORD-20261110-000099");
        o.setOrderStatus(OrderConstants.STATUS_DRAFT);
        o.setCustomerId(7L);
        when(orderMapper.selectById(100L)).thenReturn(o);

        OrderException ex = catchThrowableOfType(() -> service.getOwned(100L, 99L), OrderException.class);

        // 归属不符按「不存在」处理 —— 不是 CUSTOMER_NOT_FOUND
        assertThat(ex).isNotNull();
        assertThat(ex.getErrorCode()).isEqualTo(OrderErrorCode.ORDER_NOT_FOUND);
        // 异常里不能带出那张单的任何字段
        assertThat(ex.getMessage()).isEqualTo("委托单不存在");
        assertThat(ex.getMessage()).doesNotContain("ORD-20261110-000099");
    }

    // ------------------------------------------------------------ 状态转换 (Task 4)

    @Test
    @DisplayName("submit: DRAFT → PENDING_CONFIRM, 落状态并发一条 OrderStateChangedEvent")
    void submit_draftToPendingConfirm_publishesEvent() {
        Order o = existingOrder(OrderConstants.STATUS_DRAFT);
        when(orderMapper.selectById(100L)).thenReturn(o);
        // allowedNext 的桩**不区分入参** —— 一次转换里它会被调两次:
        // requireTransition 一次 (入参 DRAFT) + toDetail 填 allowedNextStates 一次
        // (入参已经是 PENDING_CONFIRM)。用 anyString() 打桩, 两次都命中同一份返回值。
        lenient().when(stateMachineEngine.allowedNext(anyString(), anyString()))
                .thenReturn(List.of(OrderConstants.STATUS_PENDING_CONFIRM));
        when(cargoMapper.selectCount(any())).thenReturn(1L);
        when(serviceItemMapper.selectCount(any())).thenReturn(1L);

        OrderDetailView view = service.submit(100L);

        assertThat(view.orderStatus()).isEqualTo(OrderConstants.STATUS_PENDING_CONFIRM);

        ArgumentCaptor<DomainEvent> captor = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus).publish(captor.capture());
        OrderStateChangedEvent event = (OrderStateChangedEvent) captor.getValue();
        assertThat(event.eventType()).isEqualTo("order.state.changed");
        assertThat(event.getFromState()).isEqualTo(OrderConstants.STATUS_DRAFT);
        assertThat(event.getToState()).isEqualTo(OrderConstants.STATUS_PENDING_CONFIRM);
        assertThat(event.getAction()).isEqualTo("submit");
        assertThat(event.getOrderId()).isEqualTo(100L);
        assertThat(event.getTenantId()).isEqualTo(1L);
        // submit 没有原因
        assertThat(event.getReason()).isNull();
    }

    @Test
    @DisplayName("submit: 当前状态不允许转换 → STATE_TRANSITION_INVALID (409), 且不写库不发事件")
    void submit_illegalTransition_throws409() {
        Order o = existingOrder(OrderConstants.STATUS_CONFIRMED);
        when(orderMapper.selectById(100L)).thenReturn(o);
        // CONFIRMED 的下一步是 IN_OPERATION / CANCELLED / VOID —— 不含 PENDING_CONFIRM
        lenient().when(stateMachineEngine.allowedNext(anyString(), anyString()))
                .thenReturn(List.of(OrderConstants.STATUS_IN_OPERATION,
                        OrderConstants.STATUS_CANCELLED, OrderConstants.STATUS_VOID));

        OrderException ex = catchThrowableOfType(() -> service.submit(100L), OrderException.class);

        assertThat(ex).isNotNull();
        assertThat(ex.getErrorCode()).isEqualTo(OrderErrorCode.STATE_TRANSITION_INVALID);
        // 409 而不是 StateMachineException 的 400 —— 状态冲突是冲突, 不是参数错
        assertThat(ex.getErrorCode().getHttpStatus()).isEqualTo(409);
        verify(orderMapper, never()).updateById(any(Order.class));
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("cancel: 原因为空白 → REASON_REQUIRED, 且不写库不发事件")
    void cancel_blankReason_throws() {
        Order o = existingOrder(OrderConstants.STATUS_DRAFT);
        when(orderMapper.selectById(100L)).thenReturn(o);

        OrderException ex = catchThrowableOfType(() -> service.cancel(100L, "   "), OrderException.class);

        assertThat(ex).isNotNull();
        assertThat(ex.getErrorCode()).isEqualTo(OrderErrorCode.REASON_REQUIRED);
        verify(orderMapper, never()).updateById(any(Order.class));
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("cancel: 原因非空白但短于 5 字 → REASON_TOO_SHORT (400_108), 不再谎称「原因不能为空」")
    void cancel_reasonTooShort_throws() {
        Order o = existingOrder(OrderConstants.STATUS_DRAFT);
        when(orderMapper.selectById(100L)).thenReturn(o);

        OrderException ex = catchThrowableOfType(() -> service.cancel(100L, "客户改"), OrderException.class);

        assertThat(ex).isNotNull();
        assertThat(ex.getErrorCode()).isEqualTo(OrderErrorCode.REASON_TOO_SHORT);
        assertThat(ex.getErrorCode().getCode()).isEqualTo(400_108);
        assertThat(ex.getErrorCode().getHttpStatus()).isEqualTo(400);
        verify(orderMapper, never()).updateById(any(Order.class));
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("cancelOwned: 已确认 (CONFIRMED) 的单 → 客户不能自助撤, 走管理端")
    void cancelOwned_confirmedOrder_throws() {
        // V42 里 CONFIRMED → CANCELLED 的 guard 是 role:order_supervisor ——
        // 那是主管动作, 门户端直接走通用状态机等于把它开放给客户。
        Order o = existingOrder(OrderConstants.STATUS_CONFIRMED);
        when(orderMapper.selectById(100L)).thenReturn(o);
        lenient().when(stateMachineEngine.allowedNext(anyString(), anyString()))
                .thenReturn(List.of(OrderConstants.STATUS_CANCELLED));

        OrderException ex = catchThrowableOfType(
                () -> service.cancelOwned(100L, 42L, "客户临时取消"), OrderException.class);

        assertThat(ex).isNotNull();
        assertThat(ex.getErrorCode()).isEqualTo(OrderErrorCode.STATE_TRANSITION_INVALID);
        assertThat(ex.getErrorCode().getHttpStatus()).isEqualTo(409);
        verify(orderMapper, never()).updateById(any(Order.class));
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("cancelOwned: 执行中 (IN_OPERATION) 的单 → 客户不能自助撤, 走管理端")
    void cancelOwned_inOperationOrder_throws() {
        Order o = existingOrder(OrderConstants.STATUS_IN_OPERATION);
        when(orderMapper.selectById(100L)).thenReturn(o);
        lenient().when(stateMachineEngine.allowedNext(anyString(), anyString()))
                .thenReturn(List.of(OrderConstants.STATUS_CANCELLED));

        OrderException ex = catchThrowableOfType(
                () -> service.cancelOwned(100L, 42L, "客户临时取消"), OrderException.class);

        assertThat(ex).isNotNull();
        assertThat(ex.getErrorCode()).isEqualTo(OrderErrorCode.STATE_TRANSITION_INVALID);
        verify(orderMapper, never()).updateById(any(Order.class));
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("cancelOwned: 状态闸在原因闸之前 —— 已确认的单即使原因为空也先撞 409")
    void cancelOwned_stateGateBeforeReasonGate() {
        Order o = existingOrder(OrderConstants.STATUS_CONFIRMED);
        when(orderMapper.selectById(100L)).thenReturn(o);

        OrderException ex = catchThrowableOfType(
                () -> service.cancelOwned(100L, 42L, null), OrderException.class);

        assertThat(ex).isNotNull();
        // 「这张单能不能撤」比「原因写够 5 个字没有」更前置
        assertThat(ex.getErrorCode()).isEqualTo(OrderErrorCode.STATE_TRANSITION_INVALID);
        verify(orderMapper, never()).updateById(any(Order.class));
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("cancel: 原因 256 字 → REASON_TOO_LONG (400), 不撞 MySQL 1406 → 500")
    void cancel_reasonTooLong_throws() {
        Order o = existingOrder(OrderConstants.STATUS_DRAFT);
        when(orderMapper.selectById(100L)).thenReturn(o);
        // V42 的 cancel_reason / close_reason / void_reason 三列都是 VARCHAR(255)
        String tooLong = "x".repeat(OrderConstants.REASON_MAX_LENGTH + 1);

        OrderException ex = catchThrowableOfType(() -> service.cancel(100L, tooLong), OrderException.class);

        assertThat(ex).isNotNull();
        assertThat(ex.getErrorCode()).isEqualTo(OrderErrorCode.REASON_TOO_LONG);
        assertThat(ex.getErrorCode().getHttpStatus()).isEqualTo(400);
        verify(orderMapper, never()).updateById(any(Order.class));
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("cancel: 转换原因同时进事件流 (getReason) 与订单行的 cancel_reason 列")
    void cancel_reasonGoesIntoEventAndOrderRow() {
        Order o = existingOrder(OrderConstants.STATUS_DRAFT);
        when(orderMapper.selectById(100L)).thenReturn(o);
        lenient().when(stateMachineEngine.allowedNext(anyString(), anyString()))
                .thenReturn(List.of(OrderConstants.STATUS_CANCELLED));
        String reason = "客户临时取消, 改天再下单";

        service.cancel(100L, reason);

        // 订单行: 状态与 cancel_reason 列一起落
        ArgumentCaptor<Order> orderCaptor = ArgumentCaptor.forClass(Order.class);
        verify(orderMapper).updateById(orderCaptor.capture());
        assertThat(orderCaptor.getValue().getOrderStatus()).isEqualTo(OrderConstants.STATUS_CANCELLED);
        assertThat(orderCaptor.getValue().getCancelReason()).isEqualTo(reason);

        // 事件流: 同一个原因挂在 getReason() 上
        ArgumentCaptor<DomainEvent> eventCaptor = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus).publish(eventCaptor.capture());
        OrderStateChangedEvent event = (OrderStateChangedEvent) eventCaptor.getValue();
        assertThat(event.getReason()).isEqualTo(reason);
        assertThat(event.getAction()).isEqualTo("cancel");
        assertThat(event.getFromState()).isEqualTo(OrderConstants.STATUS_DRAFT);
        assertThat(event.getToState()).isEqualTo(OrderConstants.STATUS_CANCELLED);
    }

    @Test
    @DisplayName("submit: 状态 UPDATE 命中 0 行 → ORDER_CONFLICT, 且事件一条都没发出去")
    void submit_optimisticLockConflict_throwsAndDoesNotPublish() {
        Order o = existingOrder(OrderConstants.STATUS_DRAFT);
        when(orderMapper.selectById(100L)).thenReturn(o);
        lenient().when(stateMachineEngine.allowedNext(anyString(), anyString()))
                .thenReturn(List.of(OrderConstants.STATUS_PENDING_CONFIRM));
        when(cargoMapper.selectCount(any())).thenReturn(1L);
        when(serviceItemMapper.selectCount(any())).thenReturn(1L);
        // 乐观锁冲突 = UPDATE 命中 0 行
        when(orderMapper.updateById(any(Order.class))).thenReturn(0);

        OrderException ex = catchThrowableOfType(() -> service.submit(100L), OrderException.class);

        assertThat(ex).isNotNull();
        assertThat(ex.getErrorCode()).isEqualTo(OrderErrorCode.ORDER_CONFLICT);
        // 冲突时不能发出一条「其实没发生」的转换事件 (否则下游会照着它去计费)
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("confirm: 服务项金额合计为 0 → AMOUNT_INVALID, 且不写库不发事件")
    void confirm_zeroAmount_throws() {
        Order o = existingOrder(OrderConstants.STATUS_PENDING_CONFIRM);
        when(orderMapper.selectById(100L)).thenReturn(o);
        lenient().when(stateMachineEngine.allowedNext(anyString(), anyString()))
                .thenReturn(List.of(OrderConstants.STATUS_CONFIRMED));
        OrderServiceItem s = new OrderServiceItem();
        s.setId(2L);
        s.setOrderId(100L);
        s.setAmount(BigDecimal.ZERO);
        when(serviceItemMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(s));

        OrderException ex = catchThrowableOfType(() -> service.confirm(100L), OrderException.class);

        assertThat(ex).isNotNull();
        assertThat(ex.getErrorCode()).isEqualTo(OrderErrorCode.AMOUNT_INVALID);
        verify(orderMapper, never()).updateById(any(Order.class));
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("get: allowedNextStates 来自 StateMachineEngine.allowedNext")
    void get_allowedNextStatesFromEngine() {
        Order o = existingOrder(OrderConstants.STATUS_DRAFT);
        when(orderMapper.selectById(100L)).thenReturn(o);
        // 用一个任何常量表里都没有的值 —— 写死成 List.of() 的话这条立刻红
        when(stateMachineEngine.allowedNext(OrderConstants.STATE_MACHINE_CODE, OrderConstants.STATUS_DRAFT))
                .thenReturn(List.of("NEXT_A", "NEXT_B"));

        OrderDetailView view = service.get(100L);

        assertThat(view.allowedNextStates()).containsExactly("NEXT_A", "NEXT_B");
    }

    // ------------------------------------------------------------ Task 4 的两处口径修正 (锁死)

    @Test
    @DisplayName("submit: 头部枚举缺失 → ENUM_VALUE_INVALID (不是 CARGO_EMPTY)")
    void submit_missingHeaderEnum_throwsEnumValueInvalid() {
        Order o = existingOrder(OrderConstants.STATUS_DRAFT);
        o.setServiceType(null);
        when(orderMapper.selectById(100L)).thenReturn(o);
        lenient().when(stateMachineEngine.allowedNext(anyString(), anyString()))
                .thenReturn(List.of(OrderConstants.STATUS_PENDING_CONFIRM));

        OrderException ex = catchThrowableOfType(() -> service.submit(100L), OrderException.class);

        assertThat(ex).isNotNull();
        // 「头部枚举没填」与「货物明细没传」是两回事 —— 客户端要能分开处理
        assertThat(ex.getErrorCode()).isEqualTo(OrderErrorCode.ENUM_VALUE_INVALID);
        assertThat(ex.getErrorCode()).isNotEqualTo(OrderErrorCode.CARGO_EMPTY);
        verify(orderMapper, never()).updateById(any(Order.class));
        // 枚举那道闸在查明细条数之前 —— 少一次查询
        verify(cargoMapper, never()).selectCount(any());
    }

    @Test
    @DisplayName("submit: 一条货物明细都没有 → CARGO_EMPTY (明细为空仍然是这个码)")
    void submit_noCargoRows_throwsCargoEmpty() {
        Order o = existingOrder(OrderConstants.STATUS_DRAFT);
        when(orderMapper.selectById(100L)).thenReturn(o);
        lenient().when(stateMachineEngine.allowedNext(anyString(), anyString()))
                .thenReturn(List.of(OrderConstants.STATUS_PENDING_CONFIRM));
        when(cargoMapper.selectCount(any())).thenReturn(0L);

        OrderException ex = catchThrowableOfType(() -> service.submit(100L), OrderException.class);

        assertThat(ex).isNotNull();
        assertThat(ex.getErrorCode()).isEqualTo(OrderErrorCode.CARGO_EMPTY);
        verify(orderMapper, never()).updateById(any(Order.class));
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("confirmOwned: customerId 为 null → CUSTOMER_NOT_FOUND, 不是 NPE 500")
    void confirmOwned_nullCustomerId_throws() {
        // service 层不能假设调用方 (controller) 一定守规矩 —— customerId 为 null 时
        // 下面的 equals 会 NPE → GlobalExceptionHandler 的 catch-all → HTTP 500
        OrderException ex = catchThrowableOfType(
                () -> service.confirmOwned(100L, null), OrderException.class);

        assertThat(ex).isNotNull();
        assertThat(ex.getErrorCode()).isEqualTo(OrderErrorCode.CUSTOMER_NOT_FOUND);
        // 归属校验没过, 一行都不该碰
        verify(orderMapper, never()).selectById(any());
        verify(eventBus, never()).publish(any());
    }

    // ------------------------------------------------------------ 门户端编辑 (4.7)

    /**
     * 门户自助编辑的第一道闸: <b>归属不符一律按「不存在」处理</b> ——
     * 不能泄露「存在但不属于你」。
     *
     * <p>这条闸必须落在 service 层 —— controller 只是转发, 在那里断言
     * 「mock 抛了异常 controller 就抛了」是自证, 什么也证明不了。
     */
    @Test
    @DisplayName("updateOwned: 单子属于别的客户 → ORDER_NOT_FOUND (不泄露「存在但不属于你」)")
    void updateOwned_orderBelongsToAnotherCustomer_throwsOrderNotFound() {
        Order o = editableOrder("CNY", 0);
        o.setCustomerId(7L);          // 库里那张单属于 7 号客户
        when(orderMapper.selectById(100L)).thenReturn(o);

        OrderException ex = catchThrowableOfType(
                () -> service.updateOwned(100L, 99L, updateRequest(null, null)), OrderException.class);

        assertThat(ex).isNotNull();
        assertThat(ex.getErrorCode()).isEqualTo(OrderErrorCode.ORDER_NOT_FOUND);
        assertThat(ex.getMessage()).isEqualTo("委托单不存在");
        // 一行都不写
        verify(orderMapper, never()).updateById(any(Order.class));
    }

    /**
     * 门户自助编辑的第二道闸: <b>只允许 DRAFT</b> ——
     * {@code PENDING_CONFIRM} 是「已提交待客户确认」, 销售手上已经有一版,
     * 客户此刻改动会让销售手上的版本失效。
     */
    @Test
    @DisplayName("updateOwned: 非 DRAFT 态 (PENDING_CONFIRM) → ORDER_NOT_EDITABLE, 且一行都不写")
    void updateOwned_pendingConfirm_throwsNotEditable() {
        Order o = editableOrder("CNY", 0);
        o.setOrderStatus(OrderConstants.STATUS_PENDING_CONFIRM);
        when(orderMapper.selectById(100L)).thenReturn(o);

        OrderException ex = catchThrowableOfType(
                () -> service.updateOwned(100L, 42L, updateRequest(null, null)), OrderException.class);

        assertThat(ex).isNotNull();
        assertThat(ex.getErrorCode()).isEqualTo(OrderErrorCode.ORDER_NOT_EDITABLE);
        // 409 而不是 400 —— 状态冲突是冲突, 不是参数错
        assertThat(ex.getErrorCode().getHttpStatus()).isEqualTo(409);
        // 正向断言消息 —— 来源闸与状态闸**同码位** (409_102), 只断言码位的话,
        // 两条用户可见的消息互换也不会有任何测试变红; 而 Task 7 的前端正要靠
        // createdChannel 区分「状态不可改」与「我方代建」这两种提示。
        assertThat(ex.getMessage()).contains("不可自助编辑");
        verify(orderMapper, never()).updateById(any(Order.class));
        // 明细行也不许动 —— 编辑是「删旧行 + 插新行」, 闸没过就一行都不许删
        verify(cargoMapper, never()).delete(any(LambdaQueryWrapper.class));
        verify(serviceItemMapper, never()).delete(any(LambdaQueryWrapper.class));
    }

    // ------------------------------------------------------------ 建单来源 (4.8)

    /**
     * 详情视图必须带回 {@code createdChannel} —— 门户靠它区分「这张单是我方代建的」。
     *
     * <p>前端**不自己判来源** (那等于在前端复制一份后端口径), 后端下发什么就是什么。
     */
    @Test
    @DisplayName("get: 详情视图带回建单来源 createdChannel")
    void get_carriesCreatedChannel() {
        Order o = editableOrder("CNY", 0);
        o.setCreatedChannel(OrderConstants.CHANNEL_PORTAL);
        when(orderMapper.selectById(100L)).thenReturn(o);

        OrderDetailView got = service.get(100L);

        assertThat(got.createdChannel()).isEqualTo(OrderConstants.CHANNEL_PORTAL);
    }

    /**
     * 管理端建单 → 落 {@code created_channel = 'ADMIN'}。
     *
     * <p>断言要落在**插入那一刻**的实体上 —— 事后看同一个实例, 它的合计值会被
     * 后续的聚合回写改写 (来源字段本身不会被改, 但插桩取值更贴近「写进库的那一刻」)。
     */
    @Test
    @DisplayName("create: 落库 created_channel = ADMIN (管理端建单)")
    void create_stampsAdminChannel() {
        AtomicReference<String> channelAtInsert = new AtomicReference<>();
        when(orderMapper.insert(any(Order.class))).thenAnswer(inv -> {
            Order o = inv.getArgument(0);
            o.setId(100L);
            channelAtInsert.set(o.getCreatedChannel());
            return 1;
        });

        service.create(sampleRequest());

        assertThat(channelAtInsert.get()).isEqualTo(OrderConstants.CHANNEL_ADMIN);
    }

    /** 门户自助建单 → 落 {@code created_channel = 'PORTAL'}。 */
    @Test
    @DisplayName("createForCustomer: 落库 created_channel = PORTAL (门户自助建单)")
    void createForCustomer_stampsPortalChannel() {
        AtomicReference<String> channelAtInsert = new AtomicReference<>();
        when(orderMapper.insert(any(Order.class))).thenAnswer(inv -> {
            Order o = inv.getArgument(0);
            o.setId(100L);
            channelAtInsert.set(o.getCreatedChannel());
            return 1;
        });

        service.createForCustomer(42L, sampleRequest());

        assertThat(channelAtInsert.get()).isEqualTo(OrderConstants.CHANNEL_PORTAL);
    }

    // ------------------------------------------------------------ 门户编辑的两道闸 (4.8)

    /**
     * 4.8 — **来源闸**: 我方代建的单客户改不了。
     *
     * <p>为什么是硬闸: 门户的编辑是「删旧行 + 插新行」({@code replaceChildren}),
     * 而内部成本字段 ({@code supplier_id} / {@code cost_amount}) 客户**送不回来**
     * ⇒ 客户改一次, 我方填的供应商与成本额就**永久丢失**。
     *
     * <p>闸没过 ⇒ **一行都不写**（头部 UPDATE、明细软删、明细插入, 一个都不许发生）。
     */
    @Test
    @DisplayName("updateOwned: 我方代建 (ADMIN) 的单 → ORDER_NOT_EDITABLE, 且一行都不写")
    void updateOwned_adminCreatedOrder_throwsNotEditableAndWritesNothing() {
        Order o = editableOrder("CNY", 0);
        o.setCreatedChannel(OrderConstants.CHANNEL_ADMIN);
        when(orderMapper.selectById(100L)).thenReturn(o);

        OrderException ex = catchThrowableOfType(
                () -> service.updateOwned(100L, 42L, updateRequest(null, null)), OrderException.class);

        assertThat(ex).isNotNull();
        assertThat(ex.getErrorCode()).isEqualTo(OrderErrorCode.ORDER_NOT_EDITABLE);
        assertThat(ex.getMessage()).contains("由我方代建");
        // 一行都不写 —— 内部成本绝不能被抹掉
        verify(orderMapper, never()).updateById(any(Order.class));
        verify(cargoMapper, never()).delete(any(LambdaQueryWrapper.class));
        verify(serviceItemMapper, never()).delete(any(LambdaQueryWrapper.class));
        verify(cargoMapper, never()).insert(any(OrderCargo.class));
        verify(serviceItemMapper, never()).insert(any(OrderServiceItem.class));
    }

    /**
     * 4.8 — 门户自建的 DRAFT 单 ⇒ 门户**能**编辑（正向路不能被来源闸误伤）。
     */
    @Test
    @DisplayName("updateOwned: 门户自建的 DRAFT 单 → 放行, 明细被重写")
    void updateOwned_portalCreatedDraft_isAllowed() {
        Order o = editableOrder("CNY", 0);
        o.setCreatedChannel(OrderConstants.CHANNEL_PORTAL);
        when(orderMapper.selectById(100L)).thenReturn(o);
        when(cargoMapper.insert(any(OrderCargo.class))).thenReturn(1);
        when(serviceItemMapper.insert(any(OrderServiceItem.class))).thenReturn(1);

        service.updateOwned(100L, 42L, updateRequest(null, null));

        // 一次编辑发**两条** UPDATE: 头部 + replaceChildren 的聚合回写 (所以是 2 次, 不是 1 次)
        ArgumentCaptor<Order> captor = ArgumentCaptor.forClass(Order.class);
        verify(orderMapper, times(2)).updateById(captor.capture());
        // 编辑**不**能把建单来源改掉 —— 来源是「客户能不能自助编辑」的依据;
        // 哪天编辑路径上 set 了它, 我方代建的单就会被客户改掉 (内部成本被抹)。
        assertThat(captor.getAllValues().get(0).getCreatedChannel())
                .isEqualTo(OrderConstants.CHANNEL_PORTAL);
        verify(cargoMapper).insert(any(OrderCargo.class));
        verify(serviceItemMapper).insert(any(OrderServiceItem.class));
    }

    /**
     * 4.8 — **来源闸优先于状态闸**。
     *
     * <p>一张「我方代建 + PENDING_CONFIRM」的单, 报的是**来源**那句
     * （「该委托单由我方代建, 无法自助编辑, 请联系客服修改」）——
     * 因为对客户而言「请联系客服」才是可行动的信息, 而「当前状态 X 不可自助编辑」
     * 在一张本来也改不了的单上是废话。
     */
    @Test
    @DisplayName("updateOwned: 我方代建的单即使状态也不可编辑, 报的仍是来源那句")
    void updateOwned_sourceGateWins_overStateGate() {
        Order o = editableOrder("CNY", 0);
        o.setOrderStatus(OrderConstants.STATUS_PENDING_CONFIRM);
        o.setCreatedChannel(OrderConstants.CHANNEL_ADMIN);
        when(orderMapper.selectById(100L)).thenReturn(o);

        OrderException ex = catchThrowableOfType(
                () -> service.updateOwned(100L, 42L, updateRequest(null, null)), OrderException.class);

        assertThat(ex).isNotNull();
        assertThat(ex.getErrorCode()).isEqualTo(OrderErrorCode.ORDER_NOT_EDITABLE);
        assertThat(ex.getMessage()).contains("由我方代建");
        assertThat(ex.getMessage()).doesNotContain("不可自助编辑");
    }

    /**
     * 4.8 — 来源闸的方向是「失败即安全」: **来源不是 PORTAL 的值一律不放行**,
     * 哪怕它是词表外的乱值 (created_channel 没有 CHECK 约束, 乱值能落库)。
     */
    @Test
    @DisplayName("updateOwned: 建单来源是词表外的乱值 → ORDER_NOT_EDITABLE, 且一行都不写")
    void updateOwned_unknownChannel_throwsNotEditableAndWritesNothing() {
        Order o = editableOrder("CNY", 0);
        o.setCreatedChannel("GHOST");   // 词表外
        when(orderMapper.selectById(100L)).thenReturn(o);

        OrderException ex = catchThrowableOfType(
                () -> service.updateOwned(100L, 42L, updateRequest(null, null)), OrderException.class);

        assertThat(ex).isNotNull();
        assertThat(ex.getErrorCode()).isEqualTo(OrderErrorCode.ORDER_NOT_EDITABLE);
        verify(orderMapper, never()).updateById(any(Order.class));
    }

    /**
     * 4.8 — 状态为 null 的**防御性兜底**分支: 落「不可编辑」, 不是 NPE → 500。
     *
     * <p><b>生产上不可达</b> —— {@code t_order.order_status} 是
     * {@code NOT NULL DEFAULT 'DRAFT'} (V42), 库里读出来的行永远带状态;
     * 这条用例锁的是「万一没有状态, 也不许变成 500」。
     *
     * <p>锁的是这条分支本身: 将来有人把 {@code status == null ||} 那个短路删掉,
     * {@code List.of(...).contains(null)} 就会抛 NPE ⇒ 走 GlobalExceptionHandler 的
     * catch-all ⇒ HTTP 500 ⇒ 这条用例立刻红。
     */
    @Test
    @DisplayName("updateOwned: 状态为 null (防御性兜底) → ORDER_NOT_EDITABLE, 且一行都不写")
    void updateOwned_nullStatus_throwsNotEditableAndWritesNothing() {
        Order o = editableOrder("CNY", 0);
        o.setOrderStatus(null);
        when(orderMapper.selectById(100L)).thenReturn(o);

        OrderException ex = catchThrowableOfType(
                () -> service.updateOwned(100L, 42L, updateRequest(null, null)), OrderException.class);

        assertThat(ex).isNotNull();
        assertThat(ex.getErrorCode()).isEqualTo(OrderErrorCode.ORDER_NOT_EDITABLE);
        // 消息是状态闸那句 (含「不可自助编辑」), 不是来源闸那句 —— 消息拼接发生在
        // updateInternal 的调用之前, 而拼的是字符串, null 只会印成字面量 "null", 不会 NPE。
        assertThat(ex.getMessage()).contains("不可自助编辑");
        verify(orderMapper, never()).updateById(any(Order.class));
    }

    /**
     * 4.8 — **TOCTOU 回归锁 (本轮最核心的一条)**。
     *
     * <p><b>不能用「selectById 被调了几次」来锁</b> —— 路径末尾还有一次 {@code get(id)}
     * (拼返回视图用), 计数既脆又表达不到点子上。用「两次读返回不同状态」制造竞态:
     *
     * <ul>
     *   <li>第 1 次读 = {@code DRAFT} / v5 —— <b>闸看到的那一份</b>;</li>
     *   <li>第 2 次读 = {@code PENDING_CONFIRM} / v6 —— 末尾 {@code get(id)} 用的那一份
     *       (旧实现里它会是「闸之后又读了一次」拿到的那一份)。</li>
     * </ul>
     *
     * <p><b>旧实现必然红</b>: 旧实现闸读一次 → {@code update()} 里又读一次 ⇒ 写库的是
     * 第 2 次读那份 ({@code PENDING_CONFIRM} / v6) ⇒ 下面两条断言都红 ——
     * 等价于「门户的 DRAFT 闸被绕过、单子被改了」这个缺陷本身。
     */
    @Test
    @DisplayName("updateOwned: 闸与写必须看同一份快照 (TOCTOU 回归锁)")
    void updateOwned_gateAndWriteShareTheSameSnapshot() {
        Order draft = editableOrder("CNY", 0);
        draft.setId(9L);
        draft.setCustomerId(1L);
        draft.setVersion(5);
        Order submitted = editableOrder("CNY", 0);
        submitted.setId(9L);
        submitted.setCustomerId(1L);
        submitted.setOrderStatus(OrderConstants.STATUS_PENDING_CONFIRM);
        submitted.setVersion(6);
        // 第 1 次读 = 闸看到的 (DRAFT / v5); 第 2 次读 = 末尾 get(id) 用的 (PENDING_CONFIRM / v6)
        when(orderMapper.selectById(9L)).thenReturn(draft, submitted);
        when(cargoMapper.insert(any(OrderCargo.class))).thenReturn(1);
        when(serviceItemMapper.insert(any(OrderServiceItem.class))).thenReturn(1);

        service.updateOwned(9L, 1L, updateRequest(null, null));

        // 一次编辑发两条 UPDATE: 第 0 条 = 头部, 第 1 条 = replaceChildren 的聚合回写
        ArgumentCaptor<Order> captor = ArgumentCaptor.forClass(Order.class);
        verify(orderMapper, times(2)).updateById(captor.capture());
        List<Order> written = captor.getAllValues();
        // 写库的必须是**闸看到的那一份**
        assertThat(written.get(0).getOrderStatus()).isEqualTo(OrderConstants.STATUS_DRAFT);
        assertThat(written.get(0).getVersion()).isEqualTo(5);
    }

    /**
     * 4.8 — 管理端编辑路径**同样**是「闸与写共用同一次读」。
     *
     * <p>管理端不受「来源闸」限制 (我方要能改门户建的单), 但「闸与写同读」这条不变式一样成立。
     */
    @Test
    @DisplayName("update: 管理端的闸与写也共用同一次读")
    void update_gateAndWriteShareTheSameSnapshot() {
        Order draft = editableOrder("CNY", 0);
        draft.setVersion(5);
        Order submitted = editableOrder("CNY", 0);
        submitted.setOrderStatus(OrderConstants.STATUS_PENDING_CONFIRM);
        submitted.setVersion(6);
        when(orderMapper.selectById(100L)).thenReturn(draft, submitted);
        when(cargoMapper.insert(any(OrderCargo.class))).thenReturn(1);
        when(serviceItemMapper.insert(any(OrderServiceItem.class))).thenReturn(1);

        service.update(100L, updateRequest(null, null));

        ArgumentCaptor<Order> captor = ArgumentCaptor.forClass(Order.class);
        verify(orderMapper, times(2)).updateById(captor.capture());
        List<Order> written = captor.getAllValues();
        assertThat(written.get(0).getOrderStatus()).isEqualTo(OrderConstants.STATUS_DRAFT);
        assertThat(written.get(0).getVersion()).isEqualTo(5);
    }
}
