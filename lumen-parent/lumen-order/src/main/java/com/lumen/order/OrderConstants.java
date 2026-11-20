package com.lumen.order;

import java.util.List;

/**
 * 货运委托单的枚举取值与状态机常量 (Iteration 4.6).
 *
 * <p><b>状态用 ASCII 而非中文</b> —— 全仓代码一律 ASCII ({@code wms_delivery_order.status='PENDING_DISPATCH'}),
 * 中文展示名由前端本地 label map 提供 (照 {@code FinanceAdjustmentList} / {@code StatusTag} 的惯例),
 * 不塞进 {@code t_state_transition.from_state}, 也不查 sys_dict。
 *
 * <p><b>状态机是表驱动的</b> —— 真正的 from→to 合法性由 {@code t_state_transition} (seed 在 V42)
 * + {@code StateMachineEngine} 判定。本类里的 {@link #TRANSITIONS} 是**同一张表的 Java 侧镜像**,
 * 用途只有两个: (1) bootstrap 的 {@code OrderSchemaIT} 把 DB 里的 {@code t_state_transition}
 * 与本镜像逐行比对 (DB ↔ Java 两侧不再各说各话); (2) service 层取动作名。
 * 用途 (2) **只限取名** —— 本表不判合法性。
 * 它**不是**第二份状态机定义 —— service 判合法性必须走 {@code StateMachineEngine}。
 *
 * <p><b>枚举取值的暴露口径统一如下</b> —— 每组枚举取值都由一个 {@code List} 暴露,
 * 它是 service 校验的**唯一权威**; 同组的标量常量提供具名句柄 (便于代码里指名引用),
 * 取值与列表同源, 两者必须一起改。
 */
public final class OrderConstants {

    private OrderConstants() {}

    // ------------------------------------------------------------------ 状态

    public static final String STATUS_DRAFT           = "DRAFT";
    public static final String STATUS_PENDING_CONFIRM = "PENDING_CONFIRM";
    public static final String STATUS_CONFIRMED       = "CONFIRMED";
    public static final String STATUS_IN_OPERATION    = "IN_OPERATION";
    public static final String STATUS_DELIVERED       = "DELIVERED";
    public static final String STATUS_SETTLED         = "SETTLED";
    public static final String STATUS_CLOSED          = "CLOSED";
    public static final String STATUS_CANCELLED       = "CANCELLED";
    public static final String STATUS_VOID            = "VOID";

    /** 全部 9 个状态。 */
    public static final List<String> STATES = List.of(
            STATUS_DRAFT, STATUS_PENDING_CONFIRM, STATUS_CONFIRMED, STATUS_IN_OPERATION,
            STATUS_DELIVERED, STATUS_SETTLED, STATUS_CLOSED, STATUS_CANCELLED, STATUS_VOID);

    /** 终态: 进入后不可编辑业务字段, 只能读。 */
    public static final List<String> TERMINAL_STATES = List.of(
            STATUS_CLOSED, STATUS_CANCELLED, STATUS_VOID);

    /** 可编辑状态: 仅这两个。 */
    public static final List<String> EDITABLE_STATES = List.of(
            STATUS_DRAFT, STATUS_PENDING_CONFIRM);

    /**
     * 门户端客户<b>可自助撤单</b>的状态集合。
     *
     * <p><b>依据</b> —— V42 的 {@code t_state_transition} 里 {@code → CANCELLED} 共 4 条,
     * guard 分两档: {@code DRAFT} / {@code PENDING_CONFIRM} 是 {@code role:order_sales}
     * (销售受理之前), {@code CONFIRMED} / {@code IN_OPERATION} 是
     * {@code role:order_supervisor} (我方主管动作)。门户端只开放前两者。
     *
     * <p><b>为什么含 {@code DRAFT}</b> —— 门户建单就落 {@code DRAFT}, 而门户<b>没有</b>
     * 删除端点, 客户改主意必须有出口 (4.7 起的门户编辑端点也只允许 {@code DRAFT})。
     *
     * <p><b>本常量是唯一权威</b> —— order 域的 {@code OrderServiceImpl.requirePortalCancelable}
     * (放行闸) 与 customer 域的 {@code PortalFreightOrderController.portalNextStates}
     * (按钮可见性) 都从这里派生, 两边不再各写一份状态名 —— 单独改一处会让
     * 「前端亮出取消按钮、点下去 409」或「能撤却不给按钮」。
     */
    public static final List<String> PORTAL_CANCELABLE_STATES =
            List.of(STATUS_DRAFT, STATUS_PENDING_CONFIRM);

    /**
     * 门户端客户<b>可自助确认</b>的状态集合 —— 只有 {@code PENDING_CONFIRM}
     * ({@code PENDING_CONFIRM → CONFIRMED} 的 guard 是 {@code role:customer};
     * {@code DRAFT → PENDING_CONFIRM} 是 {@code role:order_sales}, 属管理端 submit)。
     *
     * <p>同样由 {@link #PORTAL_CANCELABLE_STATES} 那条纪律管着 —— 门户两处口径同源。
     */
    public static final List<String> PORTAL_CONFIRMABLE_STATES =
            List.of(STATUS_PENDING_CONFIRM);

    /**
     * 门户端客户<b>可自助编辑</b>的状态集合 —— 只有 {@code DRAFT}。
     *
     * <p><b>为什么不是 {@code PENDING_CONFIRM}</b> —— {@code PENDING_CONFIRM} 是
     * 「已提交待客户确认」, 销售手上已经有一版; 客户此刻改动会让销售手上的版本失效。
     * 销售把单 {@code return} 回 {@code DRAFT} 后, 客户才能再改。
     *
     * <p><b>与放行闸同源</b> —— order 域的放行闸 ({@code OrderServiceImpl.updateOwned})
     * 与门户 controller 的按钮可见性 ({@code PortalFreightOrderController.toPortalView})
     * 都从这里派生, 别在两处各写一份状态名。
     *
     * <p><b>⚠️ 这个常量只管「状态」那一半 (4.8)</b> —— 门户自助编辑还有<b>第二道闸</b>:
     * 建单来源必须是 {@code PORTAL} (门户自助建单); 我方代建的单
     * ({@code createdChannel = ADMIN}) 客户**不能**自助编辑, 因为门户编辑的写库是
     * 「删旧明细行 + 插新行」, 客户送不回我方的供应商与成本额 ⇒ 改一次就永久抹掉我方成本。
     * <b>来源闸不在本常量里</b> —— 它是 {@code OrderServiceImpl.requirePortalChannel}
     * 里的一道独立判定 (要按 {@code createdChannel} 逐单看, 不是一张静态状态集合)。
     * 放行闸见 {@code OrderServiceImpl.requirePortalChannel};
     * 按钮可见性见 {@code PortalFreightOrderController.toPortalView}。
     */
    public static final List<String> PORTAL_EDITABLE_STATES = List.of(STATUS_DRAFT);

    // ------------------------------------------------------------------ 状态机

    /** 状态机 code —— 与 {@code t_state_transition.state_machine_code} 的值一致。 */
    public static final String STATE_MACHINE_CODE = "ORDER";

    /**
     * 一条转换 (from, to, action)。
     *
     * @param from   起始状态 —— 对应 {@code t_state_transition.from_state}
     * @param to     目标状态 —— 对应 {@code t_state_transition.to_state}
     * @param action 动作名 —— 对应 {@code t_state_transition.transition_name}
     *               (列名是 {@code transition_name}, 不是 {@code action};
     *               本记录把它叫 action 是为了跟「用户做了什么动作」的语义对齐)
     */
    public record Transition(String from, String to, String action) {}

    /**
     * 15 条转换 —— 与 V42 的 {@code t_state_transition} seed 逐行对应
     * (from_state / to_state / transition_name 三个值全对得上)。
     *
     * <p><b>只用来取动作名, 不判合法性</b> —— 合法性一律走 {@code StateMachineEngine}
     * ({@code assertTransition} / {@code allowedNext})。本常量表不是状态机定义, 只是它的镜像。
     *
     * <p>设计文档 ({@code docs/business/order/05-委托单业务细化-v4.0.md}) 的 15 态里的
     * BOOKED / SHIPPED / IN_TRANSIT / ARRIVED_PORT / CLEARING / DELIVERING 这 6 态,
     * 其驱动方 (订舱 / 跟踪 / 报关模块) 都还没落库,
     * 本轮不 seed —— 否则 {@code allowedNext()} 会暴露一个走不通的死边。
     */
    public static final List<Transition> TRANSITIONS = List.of(
            new Transition(STATUS_DRAFT,           STATUS_PENDING_CONFIRM, "submit"),
            new Transition(STATUS_DRAFT,           STATUS_CANCELLED,       "cancel"),
            new Transition(STATUS_DRAFT,           STATUS_VOID,            "void"),
            new Transition(STATUS_PENDING_CONFIRM, STATUS_CONFIRMED,       "confirm"),
            new Transition(STATUS_PENDING_CONFIRM, STATUS_DRAFT,           "return"),
            new Transition(STATUS_PENDING_CONFIRM, STATUS_CANCELLED,       "cancel"),
            new Transition(STATUS_PENDING_CONFIRM, STATUS_VOID,            "void"),
            new Transition(STATUS_CONFIRMED,       STATUS_IN_OPERATION,    "start_operation"),
            new Transition(STATUS_CONFIRMED,       STATUS_CANCELLED,       "cancel"),
            new Transition(STATUS_CONFIRMED,       STATUS_VOID,            "void"),
            new Transition(STATUS_IN_OPERATION,    STATUS_DELIVERED,       "deliver"),
            new Transition(STATUS_IN_OPERATION,    STATUS_CANCELLED,       "cancel"),
            new Transition(STATUS_IN_OPERATION,    STATUS_VOID,            "void"),
            new Transition(STATUS_DELIVERED,       STATUS_SETTLED,         "settle"),
            new Transition(STATUS_SETTLED,         STATUS_CLOSED,          "close"));

    // ------------------------------------------------------------------ 枚举取值

    /** business_type 运输方式。 */
    public static final String BT_OCEAN_FCL  = "OCEAN_FCL";
    public static final String BT_OCEAN_LCL  = "OCEAN_LCL";
    public static final String BT_AIR        = "AIR";
    public static final String BT_RAIL       = "RAIL";
    public static final String BT_TRUCK      = "TRUCK";
    public static final String BT_EXPRESS    = "EXPRESS";
    public static final String BT_MULTIMODAL = "MULTIMODAL";
    public static final String BT_WAREHOUSE  = "WAREHOUSE";
    public static final List<String> BUSINESS_TYPES = List.of(
            BT_OCEAN_FCL, BT_OCEAN_LCL, BT_AIR, BT_RAIL,
            BT_TRUCK, BT_EXPRESS, BT_MULTIMODAL, BT_WAREHOUSE);

    /** trade_direction 贸易方向。 */
    public static final String TD_EXPORT           = "EXPORT";
    public static final String TD_IMPORT           = "IMPORT";
    public static final String TD_TRANSIT          = "TRANSIT";
    public static final String TD_TRANSIT_OVERLAND = "TRANSIT_OVERLAND";
    public static final List<String> TRADE_DIRECTIONS = List.of(
            TD_EXPORT, TD_IMPORT, TD_TRANSIT, TD_TRANSIT_OVERLAND);

    /** incoterms 贸易条款。 */
    public static final List<String> INCOTERMS = List.of(
            "EXW", "FCA", "FOB", "CFR", "CIF", "CPT", "CIP", "DAP", "DPU", "DDP");

    /** service_type 服务类型。 */
    public static final String ST_D2D = "D2D";
    public static final String ST_P2P = "P2P";
    public static final String ST_D2P = "D2P";
    public static final String ST_P2D = "P2D";
    public static final List<String> SERVICE_TYPES = List.of(ST_D2D, ST_P2P, ST_D2P, ST_P2D);

    /** calc_basis 计价基准。 */
    public static final List<String> CALC_BASES = List.of(
            "PER_SHIPMENT", "PER_CONTAINER", "PER_BOX", "PER_KG", "PER_CBM", "PER_CARGO");

    /** fee_category 费用大类。 */
    public static final List<String> FEE_CATEGORIES = List.of(
            "FREIGHT", "SURCHARGE", "CUSTOMS", "DELIVERY", "WAREHOUSE", "OTHER");

    /** fee_type 费用类型 —— 受控小枚举 (完整 50 项枚举留给下一切片的报价引擎)。 */
    public static final List<String> FEE_TYPES = List.of(
            "OCEAN_FREIGHT", "AIR_FREIGHT", "BAF", "THC", "DOC_FEE",
            "CUSTOMS", "DELIVERY", "OTHER");

    /** 服务项来源。 */
    public static final String SRC_MANUAL    = "MANUAL";
    public static final String SRC_QUOTATION = "QUOTATION";
    /** 服务项来源的全部合法取值 —— 与上面的标量常量同源。 */
    public static final List<String> SOURCES = List.of(SRC_MANUAL, SRC_QUOTATION);

    /** 汇率类型 —— 本轮只落字段, 无锁汇率逻辑。 */
    public static final List<String> EXCHANGE_RATE_TYPES = List.of("SPOT", "CONTRACT", "LOCKED");

    // ------------------------------------------------------------------ 建单来源

    /**
     * 建单来源 —— 管理端建单。
     *
     * <p>与 {@link #CHANNEL_PORTAL} 同源; 全部合法取值见 {@link #CHANNELS}。
     */
    public static final String CHANNEL_ADMIN = "ADMIN";

    /**
     * 建单来源 —— 门户自助建单。
     *
     * <p><b>只有这一类的单客户能自助编辑</b> —— 我方代建的单客户改不了:
     * 门户的编辑是「删旧行 + 插新行」, 而内部成本字段客户送不回来 ⇒
     * 客户改一次, 我方填的供应商与成本额就永久丢失。
     */
    public static final String CHANNEL_PORTAL = "PORTAL";

    /**
     * 建单来源的全部合法取值 —— 与上面的标量常量同源。
     *
     * <p><b>本词表不参与校验</b> —— 放行闸写成 {@code CHANNEL_PORTAL.equals(...)}
     * (失败即安全), 库里出现词表外的值也不拦 (见 4.8 规格)。
     * 本 List 的作用是**文档 + 将来可能的展示/筛选口径**, 不是运行时断言的依据。
     */
    public static final List<String> CHANNELS = List.of(CHANNEL_ADMIN, CHANNEL_PORTAL);

    // ------------------------------------------------------------------ 其它

    /** 委托单号规则 code —— 对应 sys_number_rule.code='ORDER' (V4 已 seed)。 */
    public static final String NUMBER_RULE_CODE = "ORDER";

    /** 原因类字段的最小长度 (取消 / 作废 / 退回)。 */
    public static final int REASON_MIN_LENGTH = 5;

    /**
     * 原因类字段的最大长度 (取消 / 作废 / 关账 / 退回) —— **由 DDL 定的**, 不是拍脑袋的数。
     *
     * <p>V42 的 {@code t_order.cancel_reason} / {@code close_reason} / {@code void_reason}
     * 三列都是 {@code VARCHAR(255)} —— 超长会撞 MySQL 1406 Data too long →
     * {@code GlobalExceptionHandler} 落 catch-all → HTTP 500, 所以 service 层必须先挡。
     */
    public static final int REASON_MAX_LENGTH = 255;
}
