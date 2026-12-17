package com.lumen.order.service;

import com.lumen.common.api.PageResult;
import com.lumen.order.dto.CreateOrderRequest;
import com.lumen.order.dto.OrderDetailView;
import com.lumen.order.dto.OrderView;
import com.lumen.order.dto.UpdateOrderRequest;

import java.util.List;

/**
 * 货运委托单业务接口 (Iteration 4.6).
 *
 * <p><b>门户端也用这个接口</b> —— {@code com.lumen.customer.controller.PortalFreightOrderController}
 * (Task 7 新建) 调下面带 {@code customerId} 的那组方法拿客户归属边界, 门户控制器不做任何状态机判定。
 */
public interface OrderService {

    // ------------------------------------------------------------ 管理端

    /** 建草稿。委托单号由 {@code NumberGenerator.generate("ORDER")} 生成。 */
    OrderView create(CreateOrderRequest request);

    /**
     * 编辑 (仅 DRAFT / PENDING_CONFIRM 可编辑, 否则抛 ORDER_NOT_EDITABLE)。
     *
     * <p><b>请求类型是 {@code UpdateOrderRequest} 而不是 {@code CreateOrderRequest}</b> ——
     * 客户归属不是可编辑字段, 那个类型里压根没有 {@code customerId} 这个位置
     * (4.7 之前编辑端点沿用建单 DTO, 于是「{@code @NotNull} 必填但服务端一律忽略」
     * 的自相矛盾契约)。
     */
    OrderDetailView update(Long id, UpdateOrderRequest request);

    /** 分页列表。 */
    PageResult<OrderView> page(long current, long size, String status, Long customerId,
                                String orderNo, String businessType);

    /**
     * 导出用的全量只读列表（4.29）：筛选条件与 {@link #page} 逐字一致，但**不分页**。
     * 由导出端点按当前筛选整表取数，不改 page 既有逻辑。
     */
    List<OrderView> listForExport(String status, Long customerId,
                                  String orderNo, String businessType);

    /** 详情。 */
    OrderDetailView get(Long id);

    // ------------------------------------------------------------ 门户端 (客户归属边界)

    /**
     * 列当前客户的委托单。
     *
     * <p><b>客户归属是硬边界</b> —— customerId 由门户端从登录身份取, 不从请求参数读;
     * customerId 为 null 时抛 {@code CUSTOMER_NOT_FOUND} (404_102「缺少客户身份」),
     * 绝不返回「所有人的单」。
     *
     * @param customerId 当前客户 id —— 为 null 时抛 {@code CUSTOMER_NOT_FOUND} (404_102)
     * @param current    页码, <b>从 1 起</b> (传 0 或负数会被归到第 1 页)
     * @param size       每页条数 (传 0 或负数兜底成 20, 上限 200)
     * @param status     状态**等值**过滤 (可空; 空白串等于不过滤)
     * @param orderNo    单号**模糊**匹配 / LIKE (可空; 空白串等于不过滤) ——
     *                   4.7 起门户端支持按单号检索
     */
    PageResult<OrderView> pageByCustomer(Long customerId, long current, long size,
                                         String status, String orderNo);

    /** 取详情。**归属不符 → ORDER_NOT_FOUND (404)**, 不是 403 —— 不能泄露「存在但不属于你」。 */
    OrderDetailView getOwned(Long id, Long customerId);

    /** 客户建单 (强制 DRAFT 态)。 */
    OrderView createForCustomer(Long customerId, CreateOrderRequest request);

    /**
     * 门户端编辑 (归属校验 + 来源闸 + 状态闸 + 状态机无关)。
     *
     * <p>归属不符 → {@code ORDER_NOT_FOUND} (404), 不泄露「存在但不属于你」。
     * 状态不可编辑 → {@code ORDER_NOT_EDITABLE} (409) —— 门户自助编辑只允许 {@code DRAFT}。
     *
     * <p><b>来源闸 → {@code ORDER_NOT_EDITABLE} (409_102)</b> —— 我方代建的单
     * (created_channel = ADMIN) 客户改不了: 客户自助编辑走「删旧行 + 插新行」,
     * 内部成本字段 (supplier_id / cost_amount) 客户送不回来 ⇒ 改一次就永久丢失。
     * 闸在 service 层 (OrderServiceImpl.requirePortalChannel), 管理端编辑**不受**此限制。
     * 来源闸**先于**状态闸。
     */
    OrderDetailView updateOwned(Long id, Long customerId, UpdateOrderRequest request);

    // ------------------------------------------------------------ 状态转换
    //
    // 11 个状态转换方法 (submit / confirm / returnToDraft / cancel / voidOrder /
    // startOperation / deliver / settle / close + 门户端 confirmOwned / cancelOwned)。
    //
    // <p><b>合法性一律由 {@code StateMachineEngine} 判定</b> —— 接口层不做状态判断,
    // 非法转换统一抛 {@code OrderErrorCode.STATE_TRANSITION_INVALID} (409_101)。
    // 带 {@code reason} 的三个方法 (returnToDraft / cancel / voidOrder) 与 close 的原因
    // 长度区间是 5..255 字 (见 {@code OrderConstants.REASON_MIN_LENGTH} /
    // {@code REASON_MAX_LENGTH})。

    /** 提交待客户确认 (DRAFT → PENDING_CONFIRM)。 */
    OrderDetailView submit(Long id);

    /** 客户确认 (PENDING_CONFIRM → CONFIRMED)。 */
    OrderDetailView confirm(Long id);

    /** 退回销售修改 (PENDING_CONFIRM → DRAFT)。 */
    OrderDetailView returnToDraft(Long id, String reason);

    /** 取消。 */
    OrderDetailView cancel(Long id, String reason);

    /** 作废。 */
    OrderDetailView voidOrder(Long id, String reason);

    /** 开始操作执行 (CONFIRMED → IN_OPERATION)。 */
    OrderDetailView startOperation(Long id);

    /** 交付 (IN_OPERATION → DELIVERED)。 */
    OrderDetailView deliver(Long id);

    /** 结算 (DELIVERED → SETTLED)。 */
    OrderDetailView settle(Long id);

    /** 关账 (SETTLED → CLOSED)。 */
    OrderDetailView close(Long id, String reason);

    /** 门户端确认 (归属校验 + 状态机)。 */
    OrderDetailView confirmOwned(Long id, Long customerId);

    /** 门户端取消 (归属校验 + 状态机)。 */
    OrderDetailView cancelOwned(Long id, Long customerId, String reason);
}
