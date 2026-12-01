package com.lumen.cs.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lumen.cs.dto.EscalationDtos.SlaEventDto;

import java.util.List;

/**
 * 从 SLA 事件历史推导「已达最高层」（Iteration 4.12）—— 纯函数，不查库、不依赖 Spring.
 *
 * <p><b>为什么必须同时看 currentLevel 与 payload.toLevel:</b>
 * L1→L2 的那条 {@code ESCALATED} 事件记的是 {@code currentLevel=L1}、payload 里 {@code toLevel=L2}；
 * 只看 {@code currentLevel} 会把「曾到达 L3」误记成 L2 ⇒ 低阶客服接手后又升一次 L3，
 * 那条 {@code ESCALATED/L2} 被 UNIQUE KEY 抑制 ⇒ 升级链再次卡死。
 *
 * <p><b>防御:</b> payload 为 {@code null} / {@code {}} / 非法 JSON / {@code toLevel} 非 L1~L3
 * ⇒ 忽略该字段，不让一条脏历史事件阻断整个租户的扫描。
 */
public final class SlaEventLevels {

    private static final String EVENT_TYPE_ESCALATED = "ESCALATED";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private SlaEventLevels() {
    }

    /**
     * 取该工单 ESCALATED 历史里已达的最高层；空历史 / 全脏数据返回 {@link SlaLevels#L1}.
     *
     * @param events 该工单的事件列表（由 {@code SlaEventService.listByException} 提供，
     *               软删行已被 MyBatis-Plus 自动过滤）
     */
    public static String highestFromEvents(List<SlaEventDto> events) {
        String highest = SlaLevels.L1;
        if (events == null) {
            return highest;
        }
        for (SlaEventDto event : events) {
            if (event == null || !EVENT_TYPE_ESCALATED.equals(event.eventType())) {
                continue;
            }
            highest = SlaLevels.highest(highest, event.currentLevel());
            highest = SlaLevels.highest(highest, readToLevel(event.payload()));
        }
        return highest;
    }

    private static String readToLevel(String payload) {
        if (payload == null || payload.isBlank()) {
            return null;
        }
        try {
            JsonNode root = MAPPER.readTree(payload);
            JsonNode node = root.get("toLevel");
            return node != null && node.isTextual() ? node.asText() : null;
        } catch (JsonProcessingException ignored) {
            return null;
        }
    }
}
