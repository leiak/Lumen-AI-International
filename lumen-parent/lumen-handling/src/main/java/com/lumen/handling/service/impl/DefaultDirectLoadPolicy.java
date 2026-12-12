package com.lumen.handling.service.impl;

import com.lumen.handling.dto.HandlingDtos;
import com.lumen.handling.service.DirectLoadPolicy;
import org.springframework.stereotype.Component;

/** 默认策略：DIRECT 模式或满负荷节点→直装；否则中转暂存. */
@Component
public class DefaultDirectLoadPolicy implements DirectLoadPolicy {
    @Override
    public HandlingDtos.LoadStrategyView decide(HandlingDtos.TaskView task, HandlingDtos.HubView hub) {
        if (task == null) {
            return new HandlingDtos.LoadStrategyView(null, "STORE", "无任务信息默认暂存");
        }
        if ("DIRECT".equals(task.tsMode())) {
            return new HandlingDtos.LoadStrategyView(task.id(), "DIRECT", "任务模式=直装直卸");
        }
        if (hub != null && ("FULL".equals(hub.hubStatus()) || "CLOSED".equals(hub.hubStatus()))) {
            return new HandlingDtos.LoadStrategyView(task.id(), "DIRECT", "中转节点不可用，改直装");
        }
        return new HandlingDtos.LoadStrategyView(task.id(), "STORE", "默认中转暂存");
    }
}
