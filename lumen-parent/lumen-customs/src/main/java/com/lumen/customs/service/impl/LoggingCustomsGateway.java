package com.lumen.customs.service.impl;

import com.lumen.customs.CustomsErrorCode;
import com.lumen.customs.CustomsException;
import com.lumen.customs.dto.CustomsDtos;
import com.lumen.customs.service.CustomsGateway;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 单一窗口日志桩：同 request_id 只受理一次；request_id 含 FAIL 时模拟拒绝. */
@Slf4j
@Component
public class LoggingCustomsGateway implements CustomsGateway {

    private final Map<String, CustomsDtos.GatewayAck> acknowledgements = new ConcurrentHashMap<>();

    @Override
    public CustomsDtos.GatewayAck submit(String declarationNo, String requestId) {
        CustomsDtos.GatewayAck cached = acknowledgements.get(requestId);
        if (cached != null) return cached;

        if (requestId != null && requestId.toUpperCase().contains("FAIL")) {
            throw new CustomsException(CustomsErrorCode.GATEWAY_REJECTED, "单一窗口模拟拒绝");
        }
        CustomsDtos.GatewayAck ack = new CustomsDtos.GatewayAck(
                "CUS-" + declarationNo, true, "ACCEPTED");
        acknowledgements.put(requestId, ack);
        log.info("[customs-gateway] declaration={} requestId={} ack={}", declarationNo, requestId, ack);
        return ack;
    }
}
