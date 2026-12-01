package com.lumen.cs.service.impl;

import com.lumen.cs.entity.CsHandlerUser;
import com.lumen.cs.mapper.CsUserRoleViewMapper;
import com.lumen.cs.service.SlaLevels;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * SLA 升级层级解析器（Iteration 4.11）—— handler ↔ level 的唯一入口.
 *
 * <p>职责：
 * <ol>
 *   <li>{@link #loadHandlers(long)} —— 一次 join 查询拿到该租户承担 cs_* 角色的用户（无 N+1），
 *       结果在一次扫描内复用；</li>
 *   <li>{@link #resolveLevel(String, List)} —— 字符串启发式 → 角色查询 → L1；
 *       4.12 起三参重载再与历史已达最高层取大（见 {@link #resolveLevel(String, List, String)}）；</li>
 *   <li>{@link #pickUserForLevel(long, String, List)} —— 选该层的真实处理人，
 *       没有真人时兜底 {@code system_{tenantId}_{level}}（存量行为不变）。</li>
 * </ol>
 *
 * <p><b>为什么 handler 里不再带角色码:</b> {@code wms_delivery_exception.handler} 是人可见字段
 * （{@code investigate()} 写进去的就是纯用户名）⇒ 4.11 决定存<b>纯用户名</b>，
 * 层级靠<b>查角色</b>还原，而不是靠字符串猜。
 */
@Component
public class SlaLevelResolver {

    private final CsUserRoleViewMapper userRoleMapper;

    public SlaLevelResolver(CsUserRoleViewMapper userRoleMapper) {
        this.userRoleMapper = userRoleMapper;
    }

    /**
     * 该租户下承担 cs_supervisor / cs_manager 的活跃用户（按 user_id 升序）.
     *
     * <p>⚠ 调用前必须 {@code TenantContext.set(tenantId)}（见 mapper 的 javadoc）。
     */
    public List<CsHandlerUser> loadHandlers(long tenantId) {
        return userRoleMapper.selectCsHandlers(tenantId);
    }

    /**
     * handler → 当前层级.
     *
     * <p>顺序：{@code system_{tid}_{L2|L3}} 假名 → 含 {@code cs_manager}/{@code cs_supervisor} 的
     * 存量启发式 → 按用户名查角色 → L1。
     *
     * @param handlers 该租户的 cs 处理人；可为 {@code null} / 空（查不到角色时）
     */
    public String resolveLevel(String handlerUsername, List<CsHandlerUser> handlers) {
        return resolveLevel(handlerUsername, handlers, SlaLevels.L1);
    }

    /**
     * handler → 层级，再与该工单<b>历史已达最高层</b>取大（Iteration 4.12 产品口径）.
     *
     * <p>低阶客服接手已升级工单时，{@code handler} 会回落成普通用户名，
     * 但历史最高层保证层级不回落 ⇒ 不会因为 {@code UNIQUE KEY} 抑制重复升级而把链卡死。
     * 计时起点不受影响（不因换人重置）。
     *
     * @param achievedLevel 历史已达最高层（{@code SlaEventService#getHighestLevel} 或
     *                      {@code SlaEventLevels#highestFromEvents} 的结果）；null 按 L1 处理
     */
    public String resolveLevel(String handlerUsername, List<CsHandlerUser> handlers,
                               String achievedLevel) {
        String handlerLevel = resolveFromHandler(handlerUsername, handlers);
        return SlaLevels.highest(handlerLevel, achievedLevel);
    }

    private String resolveFromHandler(String handlerUsername, List<CsHandlerUser> handlers) {
        if (handlerUsername == null || handlerUsername.isBlank()) {
            return SlaLevels.L1;
        }
        String systemLevel = SlaLevels.systemLevel(handlerUsername);
        if (systemLevel != null) {
            return systemLevel;
        }
        String byName = SlaLevels.fromHandlerName(handlerUsername);
        if (byName != null) {
            return byName;
        }
        return levelOfUser(handlerUsername, handlers);
    }

    /**
     * 该层的目标处理人：租户内第一个承担对应角色的活跃用户。
     *
     * <p><b>兜底</b>：该租户没有对应角色的用户 ⇒ {@code system_{tenantId}_{level}}
     * ⇒ 存量行为不变（既有单测 {@code assertThat(ev.getNewHandlerUsername()).isEqualTo("system_1_L2")} 继续成立）。
     */
    public String pickUserForLevel(long tenantId, String level, List<CsHandlerUser> handlers) {
        String roleCode = SlaLevels.roleCodeOf(level);
        if (roleCode != null && handlers != null) {
            for (CsHandlerUser h : handlers) {
                if (roleCode.equals(h.getRoleCode())) {
                    return h.getUsername();
                }
            }
        }
        return "system_" + tenantId + "_" + level;
    }

    /** 按用户名在该租户的 cs 处理人里找层级；同一个人两个角色时以 L3 为准（更高层）。 */
    private String levelOfUser(String username, List<CsHandlerUser> handlers) {
        if (handlers == null) {
            return SlaLevels.L1;
        }
        String level = null;
        for (CsHandlerUser h : handlers) {
            if (!username.equals(h.getUsername())) {
                continue;
            }
            String tier = SlaLevels.tierOfRole(h.getRoleCode());
            if (tier == null) {
                continue;
            }
            if (SlaLevels.L3.equals(tier)) {
                return SlaLevels.L3;
            }
            level = SlaLevels.L2;
        }
        return level != null ? level : SlaLevels.L1;
    }
}
