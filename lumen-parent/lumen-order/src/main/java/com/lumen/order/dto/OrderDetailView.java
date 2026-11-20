package com.lumen.order.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 委托单详情 (Iteration 4.6).
 *
 * <p>{@code allowedNextStates} = {@code StateMachineEngine.allowedNext("ORDER", 当前态)},
 * 前端据此渲染可执行动作按钮 —— 这是本轮唯一一处「表驱动状态机反向驱动 UI」的地方。
 * <br><b>门户端例外</b>: 门户视图会把这一列收窄成「客户自己点得到的」那一组
 * (见 {@code PortalFreightOrderController.portalNextStates}), 管理端才是整张状态机的出边。
 *
 * <p><b>由 {@code OrderServiceImpl.toDetail} 计算</b> —— 该实现已注入
 * {@code StateMachineEngine}, 走 {@code stateMachineEngine.allowedNext(
 * OrderConstants.STATE_MACHINE_CODE, orderStatus)}; 引擎返回 null 时兜底成
 * {@code List.of()} (见 {@code OrderServiceImpl.allowedNextStates})。
 *
 * <p><b>{@code editable} = 「这张单现在能不能编辑」, 由后端说了算</b> (4.7 / 4.8) ——
 * 管理端口径是 {@code EDITABLE_STATES} (DRAFT / PENDING_CONFIRM); 门户端由
 * {@code PortalFreightOrderController.toPortalView} 收窄成
 * 「<b>状态在 {@code PORTAL_EDITABLE_STATES} 里 (只有 DRAFT)</b> <b>且建单来源是
 * {@code PORTAL} (门户自助建单)</b>」—— 4.8 起门户还叠了一道<b>来源闸</b>:
 * 我方代建的单 ({@code createdChannel = ADMIN}) 客户**不能**自助编辑,
 * 因为门户编辑的写库是「删旧明细行 + 插新行」, 客户送不回我方的供应商与成本额
 * ⇒ 改一次就永久抹掉我方成本。放行闸见
 * {@code OrderServiceImpl.requirePortalChannel}。
 * 前端<b>不要自己判状态、也不自己判来源</b> ——
 * 自己判就等于在前端复制一份状态口径, 漏改就会出现「亮着编辑按钮、点下去 409」。
 */
public record OrderDetailView(
        Long id,
        String orderNo,
        Long customerId,
        String businessType,
        String tradeDirection,
        String incoterms,
        String serviceType,
        String originAddress,
        String destAddress,
        BigDecimal totalQty,
        BigDecimal totalWeightKg,
        BigDecimal totalVolumeCbm,
        String orderStatus,
        String settlementCurrency,
        LocalDate etd,
        LocalDate eta,
        LocalDateTime createdAt,
        LocalDate cargoReadyDate,
        Integer containerQty,
        String containerTypeCode,
        String marksAndNos,
        String cargoDescription,
        Integer isDangerous,
        Integer isOversized,
        String temperatureRange,
        String remark,
        String cancelReason,
        String closeReason,
        String voidReason,
        LocalDateTime submittedAt,
        LocalDateTime confirmedAt,
        LocalDateTime deliveredAt,
        LocalDateTime settledAt,
        LocalDateTime closedAt,
        Long createdBy,
        Long updatedBy,
        /**
         * 4.8 — 建单来源: {@code ADMIN}(管理端建单) / {@code PORTAL}(门户自助建单)。
         *
         * <p><b>它回答的是「这张单客户能不能自助编辑」</b> —— 客户自助编辑会把我方
         * 填的供应商与成本额永久抹掉 (明细是「删旧行 + 插新行」, 客户送不回成本字段)
         * ⇒ <b>我方代建的单不能由客户自助改</b> (管理端不受此限制 ——
         * 我方要能改客户建的单)。
         */
        String createdChannel,
        List<CargoView> cargo,
        List<ServiceItemView> serviceItems,
        List<String> allowedNextStates,
        /**
         * 4.7 / 4.8 — 当前状态是否可编辑。
         *
         * <p>管理端: DRAFT / PENDING_CONFIRM ({@code OrderConstants.EDITABLE_STATES})。
         *
         * <p>门户端 (4.8 起是<b>两个条件同时满足</b>): 状态在
         * {@code OrderConstants.PORTAL_EDITABLE_STATES} 里 (只有 DRAFT)
         * <b>且</b> 建单来源是 {@code PORTAL} (门户自助建单) —— 我方代建的单
         * ({@code createdChannel = ADMIN}) 客户**不能**自助编辑, 因为门户编辑的写库是
         * 「删旧明细行 + 插新行」, 客户送不回我方的供应商与成本额 ⇒ 改一次就永久抹掉我方成本。
         *
         * <p>放行闸见 {@code OrderServiceImpl.requirePortalChannel}; 按钮可见性见
         * {@code PortalFreightOrderController.toPortalView}。
         */
        boolean editable
) {

    /**
     * 返回一份换掉服务项的副本 —— 其余 40 个组件逐个原样保留。
     * 门户端用它把内部成本从服务项里摘掉 (见 ServiceItemView#withoutInternalCost)。
     */
    public OrderDetailView withServiceItems(List<ServiceItemView> newServiceItems) {
        return new OrderDetailView(id, orderNo, customerId, businessType, tradeDirection,
                incoterms, serviceType, originAddress, destAddress, totalQty, totalWeightKg,
                totalVolumeCbm, orderStatus, settlementCurrency, etd, eta, createdAt,
                cargoReadyDate, containerQty, containerTypeCode, marksAndNos, cargoDescription,
                isDangerous, isOversized, temperatureRange, remark, cancelReason, closeReason,
                voidReason, submittedAt, confirmedAt, deliveredAt, settledAt, closedAt,
                createdBy, updatedBy, createdChannel, cargo, newServiceItems, allowedNextStates, editable);
    }

    /**
     * 返回一份换掉 allowedNextStates 的副本 —— 其余 40 个组件逐个原样保留。
     *
     * <p><b>门户端用它裁掉客户看不到的内部状态</b> —— 管理端的 allowedNextStates
     * 是整张状态机的出边 (含 VOID / IN_OPERATION / SETTLED / CLOSED 这些内部动作),
     * 直接返给客户等于把我方内部流转暴露出去, 而且已确认的单会因为
     * 「CONFIRMED → CANCELLED 是主管动作」而多出一个「取消」按钮, 客户一点必撞 409。
     */
    public OrderDetailView withAllowedNextStates(List<String> newAllowedNextStates) {
        return new OrderDetailView(id, orderNo, customerId, businessType, tradeDirection,
                incoterms, serviceType, originAddress, destAddress, totalQty, totalWeightKg,
                totalVolumeCbm, orderStatus, settlementCurrency, etd, eta, createdAt,
                cargoReadyDate, containerQty, containerTypeCode, marksAndNos, cargoDescription,
                isDangerous, isOversized, temperatureRange, remark, cancelReason, closeReason,
                voidReason, submittedAt, confirmedAt, deliveredAt, settledAt, closedAt,
                createdBy, updatedBy, createdChannel, cargo, serviceItems, newAllowedNextStates, editable);
    }

    /**
     * 返回一份换掉 editable 的副本 —— 其余 40 个组件逐个原样保留。
     *
     * <p><b>门户端用它把可编辑态收窄成「DRAFT 且门户自建」</b> —— 管理端的 editable 是
     * EDITABLE_STATES (DRAFT / PENDING_CONFIRM); 客户自助编辑只允许 DRAFT (状态那一半,
     * 见 {@code OrderConstants.PORTAL_EDITABLE_STATES}), 且 4.8 起还要叠一道<b>来源闸</b>:
     * 我方代建的单 (createdChannel = ADMIN) 客户不能自助编辑。
     */
    public OrderDetailView withEditable(boolean newEditable) {
        return new OrderDetailView(id, orderNo, customerId, businessType, tradeDirection,
                incoterms, serviceType, originAddress, destAddress, totalQty, totalWeightKg,
                totalVolumeCbm, orderStatus, settlementCurrency, etd, eta, createdAt,
                cargoReadyDate, containerQty, containerTypeCode, marksAndNos, cargoDescription,
                isDangerous, isOversized, temperatureRange, remark, cancelReason, closeReason,
                voidReason, submittedAt, confirmedAt, deliveredAt, settledAt, closedAt,
                createdBy, updatedBy, createdChannel, cargo, serviceItems, allowedNextStates, newEditable);
    }
}
