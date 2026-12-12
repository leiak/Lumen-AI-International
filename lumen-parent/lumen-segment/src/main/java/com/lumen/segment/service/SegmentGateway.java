package com.lumen.segment.service;

import com.lumen.segment.dto.SegmentDtos;

/** 段承运人通道端口：本轮只做日志桩 + 幂等 + 失败注入. */
public interface SegmentGateway {
    SegmentDtos.GatewayAck notify(String segmentNoLabel, String requestId);
}
