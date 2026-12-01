package com.lumen.cs.service;

import com.lumen.cs.entity.CsHandlerUser;
import com.lumen.cs.mapper.CsUserRoleViewMapper;
import com.lumen.cs.service.impl.SlaLevelResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * {@link SlaLevelResolver} 单元测试（Iteration 4.11）.
 *
 * <p>用<b>真 resolver + mock mapper</b>（不是 mock resolver）⇒ 断言的是真实规则。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("SlaLevelResolver 层级解析单元测试")
class SlaLevelResolverTest {

    @Mock
    private CsUserRoleViewMapper userRoleMapper;

    private SlaLevelResolver resolver;

    @BeforeEach
    void setUp() {
        resolver = new SlaLevelResolver(userRoleMapper);
    }

    @Test
    @DisplayName("loadHandlers: 一次查询拿全该租户的 cs 处理人")
    void loadHandlers_returnsMapperResult() {
        CsHandlerUser u = handler(1L, "alice", "cs_supervisor");
        when(userRoleMapper.selectCsHandlers(42L)).thenReturn(List.of(u));

        assertThat(resolver.loadHandlers(42L)).containsExactly(u);
    }

    @Test
    @DisplayName("resolveLevel: system_{tid}_{L2} 假名能回读 → L2 (不卡在 L1)")
    void resolveLevel_systemName_isL2() {
        assertThat(resolver.resolveLevel("system_1_L2", List.of())).isEqualTo("L2");
        assertThat(resolver.resolveLevel("system_1_L3", List.of())).isEqualTo("L3");
    }

    @Test
    @DisplayName("resolveLevel: 存量启发式仍然成立 (cs_supervisor_42 → L2, cs_manager_1 → L3)")
    void resolveLevel_legacyHeuristic_stillWorks() {
        assertThat(resolver.resolveLevel("cs_supervisor_42", List.of())).isEqualTo("L2");
        assertThat(resolver.resolveLevel("cs_manager_1", List.of())).isEqualTo("L3");
    }

    @Test
    @DisplayName("resolveLevel: 真人用户名按角色还原层级 (alice@cs_supervisor → L2)")
    void resolveLevel_realUser_usesRole() {
        List<CsHandlerUser> handlers = List.of(
            handler(1L, "alice", "cs_supervisor"),
            handler(2L, "bob", "cs_manager"));
        assertThat(resolver.resolveLevel("alice", handlers)).isEqualTo("L2");
        assertThat(resolver.resolveLevel("bob", handlers)).isEqualTo("L3");
    }

    @Test
    @DisplayName("resolveLevel: 查不到角色的普通客服 → L1; null/blank → L1")
    void resolveLevel_plainUser_isL1() {
        List<CsHandlerUser> handlers = List.of(handler(1L, "alice", "cs_supervisor"));
        assertThat(resolver.resolveLevel("客服Alice", handlers)).isEqualTo("L1");
        assertThat(resolver.resolveLevel(null, handlers)).isEqualTo("L1");
        assertThat(resolver.resolveLevel("", handlers)).isEqualTo("L1");
    }

    @Test
    @DisplayName("pickUserForLevel: 取该租户第一个持有该角色的用户")
    void pickUserForLevel_picksRealUser() {
        List<CsHandlerUser> handlers = List.of(
            handler(1L, "alice", "cs_supervisor"),
            handler(2L, "bob", "cs_manager"));
        assertThat(resolver.pickUserForLevel(42L, "L2", handlers)).isEqualTo("alice");
        assertThat(resolver.pickUserForLevel(42L, "L3", handlers)).isEqualTo("bob");
    }

    @Test
    @DisplayName("pickUserForLevel: 没有真人 → 兜底 system_{tenantId}_{level} (存量行为不变)")
    void pickUserForLevel_fallsBackToSystemName() {
        assertThat(resolver.pickUserForLevel(1L, "L2", List.of())).isEqualTo("system_1_L2");
        assertThat(resolver.pickUserForLevel(1L, "L3", null)).isEqualTo("system_1_L3");
    }

    @Test
    @DisplayName("resolveLevel: 普通客服 + 历史已达 L3 → L3（4.12 产品口径）")
    void resolveLevel_plainHandler_withAchievedL3_returnsL3() {
        assertThat(resolver.resolveLevel("客服Alice", List.of(), "L3")).isEqualTo("L3");
    }

    @Test
    @DisplayName("resolveLevel: 主管 handler + 历史 L2 → 仍 L2（不抬高也不回落）")
    void resolveLevel_supervisor_withAchievedL2_returnsL2() {
        List<CsHandlerUser> handlers = List.of(handler(1L, "alice", "cs_supervisor"));
        assertThat(resolver.resolveLevel("alice", handlers, "L2")).isEqualTo("L2");
    }

    @Test
    @DisplayName("resolveLevel: 旧两参重载仍按 handler 判定（兼容 4.11）")
    void resolveLevel_twoParam_overload_stillWorks() {
        List<CsHandlerUser> handlers = List.of(handler(1L, "alice", "cs_supervisor"));
        assertThat(resolver.resolveLevel("alice", handlers)).isEqualTo("L2");
        assertThat(resolver.resolveLevel("客服Alice", handlers)).isEqualTo("L1");
    }

    private static CsHandlerUser handler(Long userId, String username, String roleCode) {
        CsHandlerUser h = new CsHandlerUser();
        h.setUserId(userId);
        h.setUsername(username);
        h.setRoleCode(roleCode);
        return h;
    }
}
