package com.lumen.cs.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link SlaLevels} 单元测试（Iteration 4.11）.
 *
 * <p>断言内容与 4.11 之前 {@code ExceptionSlaAggregationService.inferLevel} 的 5 条静态用例
 * <b>一一对应</b>（含 cs_manager → L3、含 cs_supervisor → L2、普通 → L1、null/blank → L1），
 * 差别只有一处：判不出来时现在返回 {@code null}（而不是 L1）⇒ 「判不出来」与「就是 L1」被区分开。
 */
@DisplayName("SlaLevels 层级规则单元测试")
class SlaLevelsTest {

    @Test
    @DisplayName("fromHandlerName: 含 cs_manager → L3")
    void fromHandlerName_manager_isL3() {
        assertThat(SlaLevels.fromHandlerName("cs_manager_1")).isEqualTo("L3");
    }

    @Test
    @DisplayName("fromHandlerName: 含 cs_supervisor → L2")
    void fromHandlerName_supervisor_isL2() {
        assertThat(SlaLevels.fromHandlerName("cs_supervisor_42")).isEqualTo("L2");
    }

    @Test
    @DisplayName("fromHandlerName: 普通客服 → 判不出来 (null)")
    void fromHandlerName_normal_isUnknown() {
        assertThat(SlaLevels.fromHandlerName("客服Alice")).isNull();
    }

    @Test
    @DisplayName("fromHandlerName: null / blank → 判不出来 (null)")
    void fromHandlerName_nullOrBlank_isUnknown() {
        assertThat(SlaLevels.fromHandlerName(null)).isNull();
        assertThat(SlaLevels.fromHandlerName("")).isNull();
        assertThat(SlaLevels.fromHandlerName("   ")).isNull();
    }

    @Test
    @DisplayName("systemLevel: system_{tenantId}_{L2|L3} → 对应层级")
    void systemLevel_readsBackFakeName() {
        assertThat(SlaLevels.systemLevel("system_1_L2")).isEqualTo("L2");
        assertThat(SlaLevels.systemLevel("system_100999_L3")).isEqualTo("L3");
    }

    @Test
    @DisplayName("systemLevel: 非该形态 → null (真人账号名不会被误判)")
    void systemLevel_otherShape_isNull() {
        assertThat(SlaLevels.systemLevel("system_admin")).isNull();
        assertThat(SlaLevels.systemLevel("system_1_L4")).isNull();
        assertThat(SlaLevels.systemLevel("alice")).isNull();
        assertThat(SlaLevels.systemLevel(null)).isNull();
    }

    @Test
    @DisplayName("roleCodeOf / tierOfRole 互为映射")
    void roleCodeAndTierAreInverse() {
        assertThat(SlaLevels.roleCodeOf("L2")).isEqualTo("cs_supervisor");
        assertThat(SlaLevels.roleCodeOf("L3")).isEqualTo("cs_manager");
        assertThat(SlaLevels.roleCodeOf("L1")).isNull();
        assertThat(SlaLevels.tierOfRole("cs_supervisor")).isEqualTo("L2");
        assertThat(SlaLevels.tierOfRole("cs_manager")).isEqualTo("L3");
        assertThat(SlaLevels.tierOfRole("customer_service")).isNull();
    }

    @Test
    @DisplayName("highest: L2 与 L3 取 L3")
    void highest_L2_L3_isL3() {
        assertThat(SlaLevels.highest("L2", "L3")).isEqualTo("L3");
        assertThat(SlaLevels.highest("L3", "L2")).isEqualTo("L3");
    }

    @Test
    @DisplayName("highest: null 按 L1 处理")
    void highest_null_treatedAsL1() {
        assertThat(SlaLevels.highest((String) null, null)).isEqualTo("L1");
        assertThat(SlaLevels.highest(null, "L2")).isEqualTo("L2");
    }

    @Test
    @DisplayName("highest: 未知层级按 L1 处理")
    void highest_unknown_treatedAsL1() {
        assertThat(SlaLevels.highest("L9", "L2")).isEqualTo("L2");
        assertThat(SlaLevels.highest("L9", "L9")).isEqualTo("L1");
    }

    @Test
    @DisplayName("highest: 可变参取最大")
    void highest_varargs_picksMax() {
        assertThat(SlaLevels.highest("L1", "L2", "L1", "L3", "L1")).isEqualTo("L3");
        assertThat(SlaLevels.highest()).isEqualTo("L1");
    }
}
