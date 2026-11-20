package com.lumen.customer.controller;

import com.lumen.common.api.PageResult;
import com.lumen.common.api.R;
import com.lumen.customer.dto.PortalCancelFreightOrderRequest;
import com.lumen.customer.dto.PortalFreightOrderRequest;
import com.lumen.customer.web.PortalIdentity;
import com.lumen.order.OrderConstants;
import com.lumen.order.dto.CreateOrderRequest;
import com.lumen.order.dto.OrderDetailView;
import com.lumen.order.dto.OrderView;
import com.lumen.order.dto.ServiceItemRequest;
import com.lumen.order.dto.ServiceItemView;
import com.lumen.order.dto.UpdateOrderRequest;
import com.lumen.order.service.OrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

/**
 * 客户门户货运委托单 controller (Iteration 4.6).
 *
 * <p>路由前缀 {@code /api/customer/freight-order} —— 与既有城配下单
 * ({@code /api/customer/order}) <b>完全分开</b>, 两者互不影响。
 * {@code CustomerContextFilter} 按 URL 前缀 {@code /api/customer/} 判定门户路由,
 * 所以这个前缀天然受门户鉴权保护。
 *
 * <p>6 个端点:
 * <ol>
 *   <li>GET  {@code /}                — {@code customer:freight_order:view}   — 我的委托单列表 (可按 status / orderNo 过滤)</li>
 *   <li>GET  {@code /{id}}            — {@code customer:freight_order:view}   — 详情 (跨客户 404)</li>
 *   <li>POST {@code /}                — {@code customer:freight_order:create} — 建单 (落 DRAFT)</li>
 *   <li>POST {@code /{id}/confirm}    — {@code customer:freight_order:confirm} — PENDING_CONFIRM → CONFIRMED</li>
 *   <li>POST {@code /{id}/cancel}     — {@code customer:freight_order:cancel}  — DRAFT / PENDING_CONFIRM → CANCELLED</li>
 *   <li>PUT  {@code /{id}}            — {@code customer:freight_order:update}  — 客户自助编辑 (DRAFT 且门户自建)</li>
 * </ol>
 *
 * <p><b>客户能自助撤单的状态只有 {@code DRAFT} / {@code PENDING_CONFIRM}</b> ——
 * 依据是 V42 的 {@code t_state_transition} 的 guard 分档:
 * {@code DRAFT → CANCELLED} / {@code PENDING_CONFIRM → CANCELLED} 的
 * {@code guard_expression} 是 {@code role:order_sales} (销售受理前), 而
 * {@code CONFIRMED → CANCELLED} / {@code IN_OPERATION → CANCELLED} 是
 * {@code role:order_supervisor} —— 那是**我方主管**的撤单动作 (已确认 = 合同已成立),
 * 门户端不开放。已确认及以后的撤单走管理端
 * {@code POST /api/v1/orders/{id}/cancel} ({@code order:cancel})。
 * 状态闸实现在 {@code OrderServiceImpl.requirePortalCancelable}。
 *
 * <p><b>这三个状态集合只在 order 域定义一次</b> —— {@link OrderConstants#PORTAL_CANCELABLE_STATES}
 * / {@link OrderConstants#PORTAL_CONFIRMABLE_STATES} / {@link OrderConstants#PORTAL_EDITABLE_STATES};
 * 放行闸与按钮可见性都从它派生。
 *
 * <p><b>门户自助编辑只允许 {@code DRAFT}</b> (4.7) <b>且门户自建</b> (4.8) ——
 * {@code PENDING_CONFIRM} 是「已提交待客户确认」, 销售手上已经有一版;
 * 客户此刻改动会让销售手上的版本失效。
 * 销售把单 {@code return} 回 {@code DRAFT} 后, 客户才能再改 (来源那一半见下一段)。
 *
 * <p><b>而且只允许客户自己在门户建的单</b> (4.8) —— 4.8 之前, 客户改一次我方代建的单,
 * 我方的成本数据就**永久丢失** (成因见 {@code toUpdateRequest} 的说明);
 * 写侧由 {@code OrderServiceImpl.requirePortalChannel} 挡掉这条路,
 * 读侧的 editable 也一并收窄 (见 {@code toPortalView})。
 *
 * <p><b>归属边界</b>: customerId 一律来自 {@link PortalIdentity#requireCounterpartyId()},
 * <b>绝不从 body / query 读</b>。跨客户访问一律 404 (不泄露存在性)。
 *
 * <p><b>异常</b>: {@code OrderException extends BizException} → 由
 * {@code GlobalExceptionHandler.handleBiz} 翻译成 404 / 409 / 400。
 * <b>本类不新建 advice</b> (spec §六·3.1)。
 *
 * <p><b>{@code /cancel} 的 body 可缺省</b> —— {@code @RequestBody(required = false)}:
 * 客户端不带 body 时必须能进到方法体 (把 reason 传 null 给 service),
 * 由 service 的 {@code requireReason} 抛 {@code REASON_REQUIRED} (400_103) /
 * {@code REASON_TOO_SHORT} (400_108)。
 * 门户模块比管理端轻 —— {@code CustomerExceptionHandler} 有
 * {@code HttpMessageNotReadableException} 分支 (返回 400 而不是 500),
 * 但错误信息会变成「参数解析失败」而不是「原因不能为空」, 语义不对。
 *
 * <p><b>内部成本双向都堵</b> —— 写入侧建单 / 编辑时把服务项的 {@code supplierId} /
 * {@code costAmount} 强制置 null; 读出侧 {@code detail} / {@code confirm} / {@code cancel}
 * / {@code update} 四个端点返回详情前再裁一次 (见 private {@code toPortalView(OrderDetailView)})。
 * 门户是对外端点, 我方采购成本与供应商名单**不能**返给客户。
 */
@RestController
@RequestMapping("/api/customer/freight-order")
@RequiredArgsConstructor
public class PortalFreightOrderController {

    private final OrderService orderService;

    // ================================================================
    //  1. GET / — 我的委托单列表
    // ================================================================

    @GetMapping
    @PreAuthorize("hasAuthority('customer:freight_order:view')")
    public R<PageResult<OrderView>> list(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "20") long size,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "orderNo", required = false) String orderNo) {
        Long customerId = PortalIdentity.requireCounterpartyId();
        return R.ok(orderService.pageByCustomer(customerId, current, size, status, orderNo));
    }

    // ================================================================
    //  2. GET /{id} — 详情
    // ================================================================

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('customer:freight_order:view')")
    public R<OrderDetailView> detail(@PathVariable Long id) {
        Long customerId = PortalIdentity.requireCounterpartyId();
        return R.ok(toPortalView(orderService.getOwned(id, customerId)));
    }

    // ================================================================
    //  3. POST / — 建单 (DRAFT)
    // ================================================================

    @PostMapping
    @PreAuthorize("hasAuthority('customer:freight_order:create')")
    public R<OrderView> create(@Valid @RequestBody PortalFreightOrderRequest req) {
        Long customerId = PortalIdentity.requireCounterpartyId();
        return R.ok(orderService.createForCustomer(customerId, toCreateRequest(customerId, req)));
    }

    // ================================================================
    //  4. POST /{id}/confirm — 客户确认
    // ================================================================

    @PostMapping("/{id}/confirm")
    @PreAuthorize("hasAuthority('customer:freight_order:confirm')")
    public R<OrderDetailView> confirm(@PathVariable Long id) {
        Long customerId = PortalIdentity.requireCounterpartyId();
        return R.ok(toPortalView(orderService.confirmOwned(id, customerId)));
    }

    // ================================================================
    //  5. POST /{id}/cancel — 客户取消
    // ================================================================

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('customer:freight_order:cancel')")
    public R<OrderDetailView> cancel(@PathVariable Long id,
                                     @RequestBody(required = false) PortalCancelFreightOrderRequest body) {
        Long customerId = PortalIdentity.requireCounterpartyId();
        return R.ok(toPortalView(
                orderService.cancelOwned(id, customerId, body == null ? null : body.reason())));
    }

    // ================================================================
    //  6. PUT /{id} — 客户自助编辑 (DRAFT 且门户自建)
    // ================================================================

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('customer:freight_order:update')")
    public R<OrderDetailView> update(@PathVariable Long id,
                                      @Valid @RequestBody PortalFreightOrderRequest req) {
        Long customerId = PortalIdentity.requireCounterpartyId();
        return R.ok(toPortalView(orderService.updateOwned(id, customerId, toUpdateRequest(req))));
    }

    // ================================================================
    //  private helpers
    // ================================================================

    /**
     * 门户 DTO → 管理端 DTO。
     *
     * <p><b>customerId 用服务端取到的那个</b> —— body 里没有这个字段, 客户端也没法指定归属。
     * {@code OrderService.createForCustomer} 里还会再强制覆盖一次 (双保险)。
     *
     * <p><b>内部成本字段被抹掉</b>: {@code costAmount} (我方成本) 与 {@code supplierId}
     * (供应商) 强制置 null —— 门户端客户**不应该**能写入我方内部成本。
     */
    private CreateOrderRequest toCreateRequest(Long customerId, PortalFreightOrderRequest req) {
        return new CreateOrderRequest(
                customerId,
                req.businessType(),
                req.tradeDirection(),
                req.incoterms(),
                req.serviceType(),
                req.originAddress(),
                req.destAddress(),
                req.cargoReadyDate(),
                req.etd(),
                req.eta(),
                req.containerQty(),
                req.containerTypeCode(),
                req.marksAndNos(),
                req.cargoDescription(),
                req.isOversized(),
                req.temperatureRange(),
                req.settlementCurrency(),
                req.remark(),
                req.cargo(),
                toPortalServiceItems(req));
    }

    /**
     * 门户请求里的服务项 → 写入用服务项 (内部成本字段已抹掉)。
     *
     * <p>建单 ({@code toCreateRequest}) 与编辑 ({@code toUpdateRequest}) <b>共用这一条</b> ——
     * 两边的内部成本口径必须一模一样, 抄两份迟早会抄歪。
     *
     * @param req 门户请求
     * @return 服务项列表; 请求没带 {@code serviceItems} 时是空列表 (不是 null)
     */
    private List<ServiceItemRequest> toPortalServiceItems(PortalFreightOrderRequest req) {
        return req.serviceItems() == null
                ? List.of()
                : req.serviceItems().stream().map(this::stripInternalCost).toList();
    }

    /**
     * 抹掉服务项里的内部成本字段 —— <b>只处理写入侧</b>;
     * 读出侧的裁剪见下面的 {@code toPortalView(OrderDetailView)}。
     */
    private ServiceItemRequest stripInternalCost(ServiceItemRequest r) {
        return new ServiceItemRequest(
                r.feeType(), r.feeName(), r.feeCategory(), r.calcBasis(),
                r.qty(), r.unitPrice(), r.amount(), r.currencyCode(),
                null, null, r.isMandatory(), r.remark());
    }

    /**
     * 门户 DTO → 编辑 DTO。
     *
     * <p><b>内部成本字段照旧抹掉</b> —— 与建单路径同一口径 (走
     * {@link #toPortalServiceItems}): 客户不能写入我方成本。
     *
     * <p><b>⚠️ 后端编辑是「删旧行 + 插新行」</b>
     * ({@code OrderServiceImpl.replaceChildren}), 请求里没带的字段**会被抹掉**。
     * 由此分出两类丢失, 严重程度完全不同:
     *
     * <p><b>(一) 客户送不回来的丢失 —— 服务项的 {@code supplierId} / {@code costAmount}。</b>
     * 读出侧 {@code toPortalView} 把这两个字段裁成 null (客户看不到),
     * 前端 TS 类型 {@code FreightOrderServiceItem} 里<b>压根没有这两个字段</b>
     * (门户侧不会有), 写入侧 {@code stripInternalCost} 又强制置 null ——
     * <b>客户没有任何途径把它们送回来</b>。而 {@code replaceChildren} 是先删后插
     * ⇒ 只要走到这条路, 我方的供应商与成本额<b>就此丢失</b>, 且不可恢复。
     * 管理端编辑没这个问题 (管理端读得到这两个字段, 能原样回传)。
     *
     * <p><b>(二) 条件丢失 —— 货物三件套 {@code cargoValue} / {@code model} / 尺寸。</b>
     * 这三个字段在 {@code FreightOrderCargo} 里真实存在, 门户**读得出来**,
     * 所以只要前端「整行回传」就<b>不会丢</b>; 只有前端不回传才会丢。
     *
     * <p><b>(一) 在 4.8 之后不再是「无条件丢失」</b> —— 门户自助编辑多了一道**来源闸**:
     * 只有客户自己在门户建的单 ({@code t_order.created_channel = 'PORTAL'}) 才能自助编辑;
     * 我方代建的单客户改不了 (闸在 service 层: {@code OrderServiceImpl.requirePortalChannel})。
     * ⇒ 管理端建的委托单, 客户的编辑请求被 409_102 拒掉, 我方填的供应商与成本额**原样保住**。
     *
     * <p>门户**自建**的单仍然会重写明细 —— 但那类单的内部成本在**建单那一刻**就是空的
     * (门户侧压根没有这两个字段), 所以**建单那一刻**「丢失」的是 0。
     *
     * <p><b>⚠️ 但「门户自建」不等于「永远不会丢成本」</b> —— 来源闸只认建单来源,
     * 不看后来有没有被补料: 我方在管理端给这类单补上供应商与成本额之后,
     * 客户再自助编辑一次, 那两个字段<b>照样被抹掉</b>。
     * (要根治得让管理端编辑保留我方已填的内部成本, 属独立切片。)
     */
    private UpdateOrderRequest toUpdateRequest(PortalFreightOrderRequest req) {
        return new UpdateOrderRequest(
                req.businessType(), req.tradeDirection(), req.incoterms(), req.serviceType(),
                req.originAddress(), req.destAddress(), req.cargoReadyDate(), req.etd(), req.eta(),
                req.containerQty(), req.containerTypeCode(), req.marksAndNos(),
                req.cargoDescription(), req.isOversized(), req.temperatureRange(),
                req.settlementCurrency(), req.remark(),
                req.cargo(), toPortalServiceItems(req));
    }

    /**
     * <b>门户视图的收口</b> —— 做三件事: 抹掉服务项里的内部成本, 收窄 allowedNextStates,
     * 收窄 editable。
     *
     * <p><b>第一件: 读出侧的内部成本裁剪</b> —— 抹掉服务项里的 {@code supplierId} (我方供应商)
     * 与 {@code costAmount} (我方成本额), 其余 12 个组件原样保留
     * ({@code ServiceItemView} 共 14 个组件, 扣掉这 2 个)。
     *
     * <p><b>为什么门户详情端点必须走这一步</b>: {@code OrderDetailView} 与管理端
     * {@code com.lumen.order.controller.OrderController#get} 返回的是<b>同一个</b>视图,
     * 它的 {@code serviceItems} 带 {@code supplierId} / {@code costAmount} —— 直接返给
     * 客户就是我方采购成本与供应商名单泄露。写入侧早就堵了 (建单强制置 null),
     * 读出侧却是开的 —— <b>半堵比不堵更糟</b>: 门户自建的单看不到成本,
     * 内部建的单客户一点就看到。所以本轮把读出侧一并堵上。
     *
     * <p><b>四个端点共用这一条路径</b> —— {@code detail} / {@code confirm} / {@code cancel}
     * / {@code update} 返回的都是 {@code OrderDetailView}, 漏掉哪一个就漏一个口子。
     *
     * <p><b>第二件: 收窄 allowedNextStates</b> —— 见 {@link #portalNextStates(String)}。
     *
     * <p><b>第三件 (4.7 / 4.8): 收窄 editable</b> —— 管理端的 editable 是
     * {@code EDITABLE_STATES} (DRAFT / PENDING_CONFIRM), 门户的自助编辑只允许 DRAFT
     * **且门户自建**。
     * 「能不能编辑」由后端下发, 前端不自己判状态 —— 前端自己判就等于复制一份状态口径,
     * 漏改就会出现「亮着编辑按钮、点下去 409」。
     *
     * <p><b>4.8 再加一道来源闸</b> —— 「状态是 DRAFT」**不够**, 还要「建单来源是 PORTAL」
     * (为什么: 我方代建的单客户一改就永久丢内部成本, 成因见 {@code toUpdateRequest} 的说明)。
     *
     * <p>⇒ 门户拿到 {@code editable=false} 的单有**两类原因**: 状态不允许 / 我方代建。
     * 响应里的 {@code createdChannel} 就是区分这两类的依据
     * (前端可据此显示「我方代建, 请联系客服」的提示;
     *  前端类型里的 {@code createdChannel} 由迭代 4.8 的前端 task 同步补上)。
     *
     * <p>列表端点不需要这一步 —— 它返回的是 {@code OrderView}, 压根没有成本字段。
     */
    private OrderDetailView toPortalView(OrderDetailView detail) {
        List<ServiceItemView> items = detail.serviceItems() == null
                ? null
                : detail.serviceItems().stream().map(ServiceItemView::withoutInternalCost).toList();
        return detail.withServiceItems(items)
                .withAllowedNextStates(portalNextStates(detail.orderStatus()))
                // 4.7 / 4.8 — 门户自助编辑 = DRAFT 且门户自建 (成因见 toUpdateRequest 的说明)
                .withEditable(portalEditable(detail));
    }

    /**
     * 门户端「这张单现在能不能自助编辑」—— 由后端说了算, 前端不自己判。
     *
     * <p><b>两个条件</b>: 状态属 {@link OrderConstants#PORTAL_EDITABLE_STATES} (只有 DRAFT)
     * <b>且</b> 建单来源是 {@link OrderConstants#CHANNEL_PORTAL}。
     *
     * <p><b>判据的顺序与写侧一致</b> —— 「来源闸<b>先于</b>状态闸」
     * ({@code OrderServiceImpl.updateOwned} 里写的就是这个顺序): 来源闸的判据是
     * 「失败即安全」的 {@code CHANNEL_PORTAL.equals(...)} —— 任何<b>不等于</b> PORTAL 的值
     * (含 null) 一律不放行 ⇒ 短路后连状态都不必看。
     * 方向写反成 {@code detail.createdChannel().equals(CHANNEL_PORTAL)} 的话,
     * 来源为 null 时会 NPE ⇒ 走 catch-all 变成 HTTP 500, 而不是安全的 {@code editable=false}。
     *
     * <p><b>状态为 null 一律按「不可编辑」处理</b> —— 与写侧
     * {@code OrderServiceImpl.updateInternal} 的 {@code status == null || !allowedStates.contains(status)}
     * 同一写法: {@code List.of(...).contains(null)} 会抛 NPE, 而「这张单现在改不了」
     * 应当是 {@code editable=false}, 不是 HTTP 500。
     */
    private boolean portalEditable(OrderDetailView detail) {
        // 来源闸先于状态闸 —— 与写侧 (OrderServiceImpl.updateOwned) 同一顺序。
        // 判据方向是「失败即安全」: CHANNEL_PORTAL.equals(...) ⇒ 不等于 PORTAL 的值
        // (含 null) 一律不放行, 且短路后连状态都不必看。
        if (!OrderConstants.CHANNEL_PORTAL.equals(detail.createdChannel())) {
            return false;
        }
        // 状态为 null 一律按「不可编辑」处理 (写法与写侧 updateInternal 的 null 兜底对齐)。
        String status = detail.orderStatus();
        return status != null && OrderConstants.PORTAL_EDITABLE_STATES.contains(status);
    }

    /**
     * 门户能触发的下一态 —— 只认「客户自己点得到的」那两个动作。
     *
     * <p><b>为什么不能直接用 {@code StateMachineEngine.allowedNext}</b> ——
     * 那是整张状态机的出边, 含客户永远触发不了的内部动作 (VOID / IN_OPERATION /
     * SETTLED / CLOSED); 而且 {@code CONFIRMED} 的出边里含 {@code CANCELLED}
     * (主管撤单), 直接下发会让前端在已确认的单上渲染出「取消委托」按钮, 客户一点必撞 409。
     *
     * <p><b>状态集合不在这里写死</b> —— 取 order 域的
     * {@link OrderConstants#PORTAL_CANCELABLE_STATES} / {@link OrderConstants#PORTAL_CONFIRMABLE_STATES}:
     * 门户端按钮可见性 (本方法) 与门户端放行闸
     * ({@code OrderServiceImpl.requirePortalCancelable}) 必须同口径, 否则会出现
     * 「前端亮出取消按钮、点下去 409」或「能撤却不给按钮」。
     */
    private List<String> portalNextStates(String orderStatus) {
        List<String> next = new ArrayList<>();
        // 状态为 null —— 不属任何可确认 / 可撤销集合, 返回空 list。
        // 与 portalEditable 同一个理由: List.of(...).contains(null) 抛 NPE,
        // 而「这张单现在没有客户能点的动作」应当是空 list, 不是 HTTP 500。
        if (orderStatus == null) {
            return next;
        }
        if (OrderConstants.PORTAL_CONFIRMABLE_STATES.contains(orderStatus)) {
            next.add(OrderConstants.STATUS_CONFIRMED);
        }
        if (OrderConstants.PORTAL_CANCELABLE_STATES.contains(orderStatus)) {
            next.add(OrderConstants.STATUS_CANCELLED);
        }
        return next;
    }
}
