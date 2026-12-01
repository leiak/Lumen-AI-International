package com.lumen.cs.service;

import com.lumen.cs.dto.EscalationDtos.SlaEventDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link SlaEventLevels} 单元测试（Iteration 4.12）.
 *
 * <p>用真实 DTO 列表驱动纯函数，覆盖「历史最高层」口径里最容易写错的一处：
 * L1→L2 的事件行记的是 {@code currentLevel=L1 / toLevel=L2}，
 * 只看 {@code currentLevel} 会把「曾到达 L3」记成 L2。
 */
@DisplayName("SlaEventLevels 历史最高层单元测试")
class SlaEventLevelsTest {

    @Test
    @DisplayName("空历史 → L1")
    void eventHistory_empty_returnsL1() {
        assertThat(SlaEventLevels.highestFromEvents(List.of())).isEqualTo("L1");
    }

    @Test
    @DisplayName("currentLevel=L1 + toLevel=L2 → L2")
    void eventHistory_currentLevelL1_and_toLevelL2_returnsL2() {
        List<SlaEventDto> events = List.of(event("ESCALATED", "L1", "{\"toLevel\":\"L2\"}"));

        assertThat(SlaEventLevels.highestFromEvents(events)).isEqualTo("L2");
    }

    @Test
    @DisplayName("只有 toLevel=L3 也必须得到 L3（最关键：别只看 currentLevel）")
    void eventHistory_toLevelL3_returnsL3() {
        List<SlaEventDto> events = List.of(event("ESCALATED", "L1", "{\"toLevel\":\"L3\"}"));

        assertThat(SlaEventLevels.highestFromEvents(events)).isEqualTo("L3");
    }

    @Test
    @DisplayName("非 ESCALATED 事件的 currentLevel 不参与")
    void eventHistory_ignoresNonEscalatedEvents() {
        List<SlaEventDto> events = List.of(event("L1_RESPONDED", "L3", "{}"));

        assertThat(SlaEventLevels.highestFromEvents(events)).isEqualTo("L1");
    }

    @Test
    @DisplayName("脏 payload（{} / 非法 JSON / 非法层级）被忽略，不抛异常")
    void eventHistory_ignoresMalformedPayload() {
        List<SlaEventDto> events = List.of(
            event("ESCALATED", "L1", "{}"),
            event("ESCALATED", "L1", "not json"),
            event("ESCALATED", "L1", "{\"toLevel\":\"L9\"}"));

        assertThat(SlaEventLevels.highestFromEvents(events)).isEqualTo("L1");
    }

    @Test
    @DisplayName("null 列表 / null 事件 / null 字段 → L1（防御）")
    void eventHistory_nullAndBlankDtoFields_returnsL1() {
        assertThat(SlaEventLevels.highestFromEvents(null)).isEqualTo("L1");
        assertThat(SlaEventLevels.highestFromEvents(Arrays.asList(null, event(null, null, null))))
            .isEqualTo("L1");
    }

    private static SlaEventDto event(String eventType, String currentLevel, String payload) {
        return new SlaEventDto(1L, 1L, 100L, eventType, currentLevel, "HIGH",
            LocalDateTime.now(), payload);
    }
}
