package com.lumen.cs.service;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SLA 升级层级的<b>唯一事实来源</b> (Iteration 4.11).
 *
 * <p>4.11 之前这份规则有两份实现（{@code EscalationServiceImpl#inferLevel} 与
 * {@code ExceptionSlaAggregationService.inferLevel}）⇒ 会漂移。本类把<b>纯字符串</b>部分收在一处，
 * 需要查库的角色判定放在 {@code SlaLevelResolver}。
 *
 * <p><b>判定顺序（承重，resolver 按这个顺序走）:</b>
 * <ol>
 *   <li>{@code system_{tenantId}_{L2|L3}} ⇒ L2 / L3 —— 4.11 新增。升级写进去的假名必须能回读，
 *       否则链自锁（写进去的 handler 下一轮读不出层级）。</li>
 *   <li>含 {@code cs_manager} ⇒ L3、含 {@code cs_supervisor} ⇒ L2 —— 4.2 起的既有启发式，
 *       存量数据（{@code cs_supervisor_42} 之类）与既有单测都依赖它，<b>不能删</b>。</li>
 *   <li>其余（含 null / blank）⇒ 判不出来 ⇒ 由调用方落到 L1 或去查角色。</li>
 * </ol>
 */
public final class SlaLevels {

    /** 一线客服。 */
    public static final String L1 = "L1";
    /** 主管（{@code cs_supervisor}）。 */
    public static final String L2 = "L2";
    /** 经理（{@code cs_manager}）。 */
    public static final String L3 = "L3";

    /** 主管角色 code ⇒ L2。 */
    public static final String ROLE_CS_SUPERVISOR = "cs_supervisor";
    /** 经理角色 code ⇒ L3。 */
    public static final String ROLE_CS_MANAGER = "cs_manager";

    /** 升级写进去的假名形态：{@code system_{tenantId}_{L2}}。 */
    private static final Pattern SYSTEM_HANDLER = Pattern.compile("^system_\\d+_(L[123])$");

    private SlaLevels() {
    }

    /**
     * handler 字符串 → 层级（<b>纯字符串启发式</b>，不查库）.
     *
     * @return {@code "L1" / "L2" / "L3"}；<b>判不出来时返回 {@code null}</b>
     *         （注意与 4.11 之前的老 {@code inferLevel} 不同：老实现判不出来时返回 {@code "L1"}，
     *          现在把「判不出来」和「就是 L1」区分开，好让调用方决定要不要去查角色）。
     */
    public static String fromHandlerName(String handlerUsername) {
        if (handlerUsername == null || handlerUsername.isBlank()) {
            return null;
        }
        if (handlerUsername.contains(ROLE_CS_MANAGER)) {
            return L3;
        }
        if (handlerUsername.contains(ROLE_CS_SUPERVISOR)) {
            return L2;
        }
        return null;
    }

    /**
     * {@code system_{tenantId}_{L2|L3}} 形态的假名 → 层级；不是这个形态返回 {@code null}。
     *
     * <p>刻意用<b>严格正则</b>（只认 {@code system_数字_L[123]}）⇒ 真人账号名
     * （例如 {@code system_admin}）不会被误判。
     */
    public static String systemLevel(String handlerUsername) {
        if (handlerUsername == null) {
            return null;
        }
        Matcher m = SYSTEM_HANDLER.matcher(handlerUsername);
        return m.matches() ? m.group(1) : null;
    }

    /**
     * 层级 → 承担该层的角色 code；L1 没有对应角色（返回 {@code null}）。
     */
    public static String roleCodeOf(String level) {
        if (L2.equals(level)) {
            return ROLE_CS_SUPERVISOR;
        }
        if (L3.equals(level)) {
            return ROLE_CS_MANAGER;
        }
        return null;
    }

    /**
     * 角色 code → 层级；不是 cs_* 角色返回 {@code null}。
     */
    public static String tierOfRole(String roleCode) {
        if (ROLE_CS_MANAGER.equals(roleCode)) {
            return L3;
        }
        if (ROLE_CS_SUPERVISOR.equals(roleCode)) {
            return L2;
        }
        return null;
    }

    /**
     * 两个层级取大（Iteration 4.12）—— 全仓唯一的层级取大实现.
     *
     * <p>{@code null} 与未知字符串一律按 {@link #L1} 处理；
     * 比较顺序固定为 {@code L1 < L2 < L3}。
     */
    public static String highest(String a, String b) {
        String left = isKnown(a) ? a : L1;
        String right = isKnown(b) ? b : L1;
        return rank(left) >= rank(right) ? left : right;
    }

    /** 可变参版本：空参数 / null 数组都返回 {@link #L1}. */
    public static String highest(String... levels) {
        String best = L1;
        if (levels == null) {
            return best;
        }
        for (String level : levels) {
            best = highest(best, level);
        }
        return best;
    }

    private static int rank(String level) {
        if (L3.equals(level)) {
            return 3;
        }
        if (L2.equals(level)) {
            return 2;
        }
        return 1;
    }

    private static boolean isKnown(String level) {
        return L1.equals(level) || L2.equals(level) || L3.equals(level);
    }
}
