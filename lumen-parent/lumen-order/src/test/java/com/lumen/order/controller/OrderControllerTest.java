package com.lumen.order.controller;

import com.lumen.common.api.PageResult;
import com.lumen.order.OrderConstants;
import com.lumen.order.dto.OrderDetailView;
import com.lumen.order.dto.OrderView;
import com.lumen.order.dto.UpdateOrderRequest;
import com.lumen.order.service.OrderExportService;
import com.lumen.order.service.OrderService;
import jakarta.validation.Valid;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * OrderController wire contract 单测 (Iteration 4.6, Task 5).
 *
 * <p>照 {@code CsExceptionControllerTest} 的做法: 直接调 controller 方法
 * (service 用 Mockito 注入), 不用 MockMvc —— 锁的是「参数名 / 返回信封 / 分页口径」
 * 这些前端真正依赖的形状。
 *
 * <p>另外三条反射用例锁的是**注解层**的形状 (纯单元测试走不到 Spring 的参数解析阶段,
 * 反射是本模块唯一能在不启容器的前提下把这些锁住的办法):
 * <ul>
 *   <li>带 reason 的 4 个端点的 {@code @RequestBody} 必须是 {@code required = false}</li>
 *   <li>13 个端点的路径与 {@code @PreAuthorize} 的权限码</li>
 *   <li>分页端点 6 个查询参数名必须显式写在 {@code @RequestParam.name} 上
 *       (否则改 Java 变量名会让前端参数静默失效)</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("OrderController 单元测试 (wire contract)")
class OrderControllerTest {

    @Mock private OrderService service;
    @Mock private OrderExportService exportService;

    @InjectMocks
    private OrderController controller;

    @Test
    @DisplayName("page: 分页参数名 current/size, 返回 R<PageResult<OrderView>>")
    void page_usesCurrentAndSize() {
        OrderView v = new OrderView(1L, "ORD-20261110-000001", 42L, "OCEAN_FCL", "EXPORT",
                "FOB", "D2D", "上海", "洛杉矶", null, null, null,
                OrderConstants.STATUS_DRAFT, "CNY", null, null, null);
        when(service.page(anyLong(), anyLong(), isNull(), isNull(), isNull(), isNull()))
                .thenReturn(PageResult.of(List.of(v), 1, 1, 20));

        var res = controller.page(1L, 20L, null, null, null, null);

        assertThat(res.getCode()).isZero();
        assertThat(res.getData().getRecords()).hasSize(1);
        assertThat(res.getData().getPageNum()).isEqualTo(1);
        assertThat(res.getData().getPageSize()).isEqualTo(20);
        verify(service).page(eq(1L), eq(20L), isNull(), isNull(), isNull(), isNull());
    }

    @Test
    @DisplayName("get: 返回 R<OrderDetailView>")
    void get_returnsDetail() {
        OrderDetailView d = new OrderDetailView(
                1L,                             // id
                "ORD-20261110-000001",          // orderNo
                42L,                            // customerId
                "OCEAN_FCL",                    // businessType
                "EXPORT",                       // tradeDirection
                "FOB",                          // incoterms
                "D2D",                          // serviceType
                null,                           // originAddress
                null,                           // destAddress
                null,                           // totalQty
                null,                           // totalWeightKg
                null,                           // totalVolumeCbm
                OrderConstants.STATUS_DRAFT,    // orderStatus
                "CNY",                          // settlementCurrency
                null,                           // etd
                null,                           // eta
                null,                           // createdAt
                null,                           // cargoReadyDate
                null,                           // containerQty
                null,                           // containerTypeCode
                null,                           // marksAndNos
                null,                           // cargoDescription
                null,                           // isDangerous
                null,                           // isOversized
                null,                           // temperatureRange
                null,                           // remark
                null,                           // cancelReason
                null,                           // closeReason
                null,                           // voidReason
                null,                           // submittedAt
                null,                           // confirmedAt
                null,                           // deliveredAt
                null,                           // settledAt
                null,                           // closedAt
                null,                           // createdBy
                null,                           // updatedBy
                null,                           // createdChannel (4.8)
                List.of(),                      // cargo
                List.of(),                      // serviceItems
                List.of(OrderConstants.STATUS_PENDING_CONFIRM), // allowedNextStates
                true);                         // editable (4.7)
        when(service.get(1L)).thenReturn(d);

        var res = controller.get(1L);

        assertThat(res.getCode()).isZero();
        assertThat(res.getData().orderNo()).isEqualTo("ORD-20261110-000001");
        assertThat(res.getData().allowedNextStates())
                .containsExactly(OrderConstants.STATUS_PENDING_CONFIRM);
    }

    @Test
    @DisplayName("cancel: body 缺省 (null) → reason 传 null 给 service, 由 service 抛 REASON_REQUIRED")
    void cancel_nullBody_passesNullReasonToService() {
        // @RequestBody(required = false) 是这条链路的生死线 ——
        // body 缺省时必须能进到方法体 (而不是在参数解析阶段炸成 500),
        // 缺省的原因由 service 的 requireReason 挡成 400。
        when(service.cancel(1L, null)).thenReturn(detail());

        var res = controller.cancel(1L, null);

        assertThat(res.getCode()).isZero();
        verify(service).cancel(1L, null);
    }

    /**
     * 带 reason 的 4 个端点的 {@code @RequestBody} 必须是 {@code required = false}。
     *
     * <p>{@code @RequestBody} 默认 {@code required = true} —— 客户端不带 body 时 Spring
     * 在参数解析阶段就抛 {@code HttpMessageNotReadableException}, 方法体进不去,
     * 那层 {@code body == null} 兜底形同虚设; 而 {@code GlobalExceptionHandler} 没有
     * 这个异常的分支 → 落 catch-all → HTTP 500 (而不是 service 抛的 400)。
     */
    @Test
    @DisplayName("return/cancel/void/close: @RequestBody 必须是 required=false (body 可缺省)")
    void reasonEndpoints_bodyIsOptional() throws Exception {
        for (String name : List.of("returnToDraft", "cancel", "voidOrder", "close")) {
            Method m = OrderController.class.getMethod(name, Long.class, Map.class);
            RequestBody rb = m.getParameters()[1].getAnnotation(RequestBody.class);
            assertThat(rb).as("%s 的 body 参数必须带 @RequestBody", name).isNotNull();
            assertThat(rb.required()).as("%s 的 @RequestBody 必须 required=false", name).isFalse();
        }
    }

    /**
     * 分页端点的 6 个查询参数名必须<b>显式写在 {@code @RequestParam} 的 {@code name} 上</b>。
     *
     * <p><b>为什么必须锁:</b> 不写 name 时, {@code @RequestParam} 靠 Spring 的编译期参数名
     * 绑定 (父 pom 继承 {@code spring-boot-starter-parent:3.2.5}, 带 {@code -parameters})。
     * 那样只要有人把 Java 变量改名 (例如 {@code current → pageNum}) 而不动前端,
     * Spring 就<b>找不到</b> {@code current} 这个查询参数 → 静默落回 {@code defaultValue}
     * → 列表永远返回第 1 页 20 条, 用户点第 2 页没反应、**也不报错**。
     *
     * <p><b>为什么读注解而不是反射参数名:</b> 反射拿到的是 Java 变量名, 与 HTTP 契约无关 ——
     * 注解里写了 name 但变量名改了, 反射读参数名照样绿, 等于没锁。
     * HTTP 契约的载体是注解上的 {@code name()}, 所以只认它。
     *
     * <p>本用例在「把 {@code name = "current"} 删掉」时必须转红 ——
     * 删掉 name 后 {@code name()} 返回空串, 与期望值 {@code "current"} 不符。
     */
    @Test
    @DisplayName("page: 6 个查询参数名显式写在 @RequestParam.name 上 (不改则静默落回默认值)")
    void page_bindsExplicitRequestParamNames() throws Exception {
        Method m = OrderController.class.getMethod(
                "page", long.class, long.class, String.class, Long.class, String.class, String.class);

        List<String> expected = List.of(
                "current", "size", "status", "customerId", "orderNo", "businessType");

        java.lang.reflect.Parameter[] params = m.getParameters();
        assertThat(params).as("page 方法应有 6 个参数").hasSize(expected.size());

        for (int i = 0; i < expected.size(); i++) {
            RequestParam rp = params[i].getAnnotation(RequestParam.class);
            assertThat(rp).as("第 %d 个参数 (%s) 必须带 @RequestParam", i, expected.get(i)).isNotNull();
            assertThat(rp.name())
                    .as("第 %d 个参数的 @RequestParam.name 必须显式等于 \"%s\" —— "
                        + "不写 name 时 Spring 靠编译期参数名绑定, 改 Java 变量名会让前端参数"
                        + "静默失效 (永远返回第 1 页)", i, expected.get(i))
                    .isEqualTo(expected.get(i));
        }
    }

    /**
     * PUT 的 body 类型必须是 {@code UpdateOrderRequest} —— 不是 {@code CreateOrderRequest}。
     *
     * <p><b>为什么锁这一条</b> —— 4.6 之前编辑端点沿用 {@code CreateOrderRequest},
     * 那个类型带 {@code @NotNull Long customerId}: 不传 → 400, 而服务端又一律忽略它
     * (归属以库里原值为准) —— 契约自相矛盾。4.7 拆出 {@code UpdateOrderRequest} 之后,
     * 「编辑时要不要传 customerId」这个问题在类型层面就没有了。
     *
     * <p>顺带锁住 {@code @Valid} —— 不带它的话 DTO 上的 jakarta 约束 (长度 / 必填)
     * 不会级联, 超长字符串会一路走到 MySQL 报 1406 → 500 而不是 400。
     */
    @Test
    @DisplayName("PUT /api/v1/orders/{id}: body 类型是 UpdateOrderRequest (不再逼调用方传 customerId)")
    void update_bindsUpdateOrderRequestBody() throws Exception {
        Method m = OrderController.class.getMethod("update", Long.class, UpdateOrderRequest.class);

        Parameter body = m.getParameters()[1];
        assertThat(body.getAnnotation(RequestBody.class)).as("body 必须带 @RequestBody").isNotNull();
        assertThat(body.getAnnotation(Valid.class)).as("body 必须带 @Valid").isNotNull();
    }

    /**
     * 13 个端点的路径与 {@code @PreAuthorize} 权限码 —— 逐条对照
     * {@code lumen-order/src/main/resources/db/migration/V42__order_schema.sql} 里
     * seed 的 10 个 {@code order:*} 权限码 (order:view / order:create / order:edit /
     * order:submit / order:confirm / order:cancel / order:void / order:operate /
     * order:settle / order:close)。抄错一个字母 → 那个端点永远 403, 所以在这里锁死。
     */
    @Test
    @DisplayName("13 个端点: 路径与 @PreAuthorize 权限码逐条对应 V42 seed")
    void endpoints_bindExpectedPathsAndAuthorities() {
        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("GET /api/v1/orders", "order:view");
        expected.put("GET /api/v1/orders/export", "order:view"); // 4.29 导出
        expected.put("GET /api/v1/orders/{id}", "order:view");
        expected.put("POST /api/v1/orders", "order:create");
        expected.put("PUT /api/v1/orders/{id}", "order:edit");
        expected.put("POST /api/v1/orders/{id}/submit", "order:submit");
        expected.put("POST /api/v1/orders/{id}/confirm", "order:confirm");
        expected.put("POST /api/v1/orders/{id}/return", "order:submit");
        expected.put("POST /api/v1/orders/{id}/cancel", "order:cancel");
        expected.put("POST /api/v1/orders/{id}/void", "order:void");
        expected.put("POST /api/v1/orders/{id}/start-operation", "order:operate");
        expected.put("POST /api/v1/orders/{id}/deliver", "order:operate");
        expected.put("POST /api/v1/orders/{id}/settle", "order:settle");
        expected.put("POST /api/v1/orders/{id}/close", "order:close");

        Map<String, String> actual = new LinkedHashMap<>();
        for (Method m : OrderController.class.getDeclaredMethods()) {
            String mapping = mappingOf(m);
            PreAuthorize pa = m.getAnnotation(PreAuthorize.class);
            assertThat(mapping).as("%s 必须有 HTTP 方法映射", m.getName()).isNotNull();
            assertThat(pa).as("%s 必须有 @PreAuthorize", m.getName()).isNotNull();
            assertThat(pa.value()).as("%s 的 @PreAuthorize 必须是 hasAuthority 形式", m.getName())
                    .startsWith("hasAuthority('").endsWith("')");
            actual.put(mapping, pa.value().substring("hasAuthority('".length(), pa.value().length() - 2));
        }

        assertThat(actual).containsExactlyInAnyOrderEntriesOf(expected);
    }

    /** 把方法上的 Spring MVC 映射注解还原成 "METHOD /path" 的字面量。 */
    private String mappingOf(Method m) {
        String prefix = OrderController.class.getAnnotation(RequestMapping.class).value()[0];
        GetMapping get = m.getAnnotation(GetMapping.class);
        if (get != null) {
            return "GET " + prefix + pathOf(get.value());
        }
        PostMapping post = m.getAnnotation(PostMapping.class);
        if (post != null) {
            return "POST " + prefix + pathOf(post.value());
        }
        PutMapping put = m.getAnnotation(PutMapping.class);
        if (put != null) {
            return "PUT " + prefix + pathOf(put.value());
        }
        return null;
    }

    /** 注解上没写路径时 (如 {@code @PostMapping} 裸写), value() 是空数组。 */
    private String pathOf(String[] values) {
        return values.length == 0 ? "" : values[0];
    }

    private OrderDetailView detail() {
        return new OrderDetailView(
                1L,                             // id
                "ORD-20261110-000001",          // orderNo
                42L,                            // customerId
                "OCEAN_FCL",                    // businessType
                "EXPORT",                       // tradeDirection
                "FOB",                          // incoterms
                "D2D",                          // serviceType
                null,                           // originAddress
                null,                           // destAddress
                null,                           // totalQty
                null,                           // totalWeightKg
                null,                           // totalVolumeCbm
                OrderConstants.STATUS_DRAFT,    // orderStatus
                "CNY",                          // settlementCurrency
                null,                           // etd
                null,                           // eta
                null,                           // createdAt
                null,                           // cargoReadyDate
                null,                           // containerQty
                null,                           // containerTypeCode
                null,                           // marksAndNos
                null,                           // cargoDescription
                null,                           // isDangerous
                null,                           // isOversized
                null,                           // temperatureRange
                null,                           // remark
                null,                           // cancelReason
                null,                           // closeReason
                null,                           // voidReason
                null,                           // submittedAt
                null,                           // confirmedAt
                null,                           // deliveredAt
                null,                           // settledAt
                null,                           // closedAt
                null,                           // createdBy
                null,                           // updatedBy
                null,                           // createdChannel (4.8)
                List.of(),                      // cargo
                List.of(),                      // serviceItems
                List.of(),                      // allowedNextStates
                true);                         // editable (4.7)
    }

    @Test
    @DisplayName("export: 按筛选取导出字节，返回带下载头的二进制响应（4.29）")
    void export_returnsBinaryWithDownloadHeaders() {
        byte[] body = "%PDF-mock".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        when(exportService.export("CONFIRMED", 7L, "DO", "OCEAN_FCL", "pdf")).thenReturn(body);

        ResponseEntity<byte[]> resp = controller.export("CONFIRMED", 7L, "DO", "OCEAN_FCL", "pdf");

        assertThat(resp.getStatusCode()).isEqualTo(org.springframework.http.HttpStatus.OK);
        assertThat(resp.getBody()).isEqualTo(body);
        assertThat(resp.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PDF);
        assertThat(resp.getHeaders().getContentDisposition().getFilename()).endsWith(".pdf");
        assertThat(resp.getHeaders().getContentLength()).isEqualTo(body.length);
    }

    @Test
    @DisplayName("export: 缺省 format=xlsx 走 xlsx 导出")
    void export_defaultsToXlsx() {
        byte[] body = "xlsx-mock".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        when(exportService.export(null, null, null, null, "xlsx")).thenReturn(body);

        ResponseEntity<byte[]> resp = controller.export(null, null, null, null, "xlsx");

        assertThat(resp.getHeaders().getContentType()).isEqualTo(XLSX_TYPE_FOR_TEST());
        assertThat(resp.getHeaders().getContentDisposition().getFilename()).endsWith(".xlsx");
    }

    /** 与 controller 的 XLSX 常量同值（测试独立拼，避免依赖私有常量）。 */
    private static MediaType XLSX_TYPE_FOR_TEST() {
        return MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    }
}
