package com.lumen.profit;

import java.util.Set;

/** 分润与成本分摊域常量（4.56）. */
public final class ProfitConstants {

    private ProfitConstants() {}

    /** 状态机 code. */
    public static final String SM_SNAPSHOT = "PROFIT_SNAPSHOT";

    /** 4.63 结算单状态机 code. */
    public static final String SM_SETTLEMENT = "PROFIT_SETTLEMENT";

    /** 编号规则 code（前缀 PFT）. */
    public static final String NO_SNAPSHOT = "PROFIT_SNAPSHOT";

    /** 编号规则 code（前缀 CST）. */
    public static final String NO_COST = "COST_ITEM";

    /** 4.63 编号规则 code（前缀 STL）. */
    public static final String NO_SETTLEMENT = "PROFIT_SETTLEMENT";

    // ---- 快照状态 ----
    public static final String SNAP_PENDING = "PENDING";
    public static final String SNAP_RUNNING = "RUNNING";
    public static final String SNAP_COMPLETED = "COMPLETED";
    public static final String SNAP_FAILED = "FAILED";

    // ---- 分摊基线 ----
    public static final String BASIS_EQUAL = "EQUAL";
    public static final String BASIS_CUSTOM = "CUSTOM";

    // ---- 分润合作方类型 ----
    public static final String PARTNER_CARRIER = "CARRIER";
    public static final String PARTNER_SALES = "SALES";

    // ---- 规则状态 ----
    public static final String RULE_ACTIVE = "ACTIVE";
    public static final String RULE_DISABLED = "DISABLED";

    // ---- 4.63 结算单状态 ----
    public static final String SETTLE_DRAFT = "DRAFT";
    public static final String SETTLE_CONFIRMED = "CONFIRMED";
    public static final String SETTLE_PAID = "PAID";
    public static final String SETTLE_CANCELLED = "CANCELLED";

    // ---- 成本类型 ----
    public static final String COST_FREIGHT = "FREIGHT";
    public static final String COST_PORT = "PORT";
    public static final String COST_TRUCKING = "TRUCKING";
    public static final String COST_CUSTOMS = "CUSTOMS";
    public static final String COST_HANDLING = "HANDLING";
    public static final String COST_WAREHOUSE = "WAREHOUSE";
    public static final String COST_OTHER = "OTHER";
    public static final Set<String> COST_TYPES = Set.of(
            COST_FREIGHT, COST_PORT, COST_TRUCKING, COST_CUSTOMS,
            COST_HANDLING, COST_WAREHOUSE, COST_OTHER);

    /** 事件聚合类型. */
    public static final String AGGREGATE_SNAPSHOT = "PROFIT_SNAPSHOT";
    public static final String AGGREGATE_COST_ITEM = "COST_ITEM";
    public static final String AGGREGATE_SETTLEMENT = "PROFIT_SETTLEMENT";
}
