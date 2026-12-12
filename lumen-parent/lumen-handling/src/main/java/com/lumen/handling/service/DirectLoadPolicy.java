package com.lumen.handling.service;

import com.lumen.handling.dto.HandlingDtos;

/** 直装/中转暂存策略端口：按装载率/时效/场地判定（可租户覆盖）. */
public interface DirectLoadPolicy {
    /** 判定转运任务应直装还是中转暂存. */
    HandlingDtos.LoadStrategyView decide(HandlingDtos.TaskView task, HandlingDtos.HubView hub);
}
