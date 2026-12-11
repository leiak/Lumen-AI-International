package com.lumen.customs.service;

import com.lumen.customs.dto.CustomsDtos;

/** 单一窗口网关端口：本轮只做日志桩 + 幂等 + 失败注入. */
public interface CustomsGateway {
    CustomsDtos.GatewayAck submit(String declarationNo, String requestId);
}
