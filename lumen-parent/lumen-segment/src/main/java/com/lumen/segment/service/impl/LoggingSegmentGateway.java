package com.lumen.segment.service.impl;

import com.lumen.segment.SegmentErrorCode;
import com.lumen.segment.SegmentException;
import com.lumen.segment.dto.SegmentDtos;
import com.lumen.segment.service.SegmentGateway;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 段通道日志桩：同 request_id 只通知一次；request_id 含 FAIL 时模拟拒绝. */
@Slf4j
@Component
public class LoggingSegmentGateway implements SegmentGateway {

    private final Map<String, SegmentDtos.GatewayAck> acknowledgements = new ConcurrentHashMap<>();

    @Override
    public SegmentDtos.GatewayAck notify(String segmentNoLabel, String requestId) {
        SegmentDtos.GatewayAck cached = acknowledgements.get(requestId);
        if (cached != null) return cached;

        if (requestId != null && requestId.toUpperCase().contains("FAIL")) {
            throw new SegmentException(SegmentErrorCode.GATEWAY_REJECTED, "段通道模拟拒绝");
        }
        SegmentDtos.GatewayAck ack = new SegmentDtos.GatewayAck("SEG-" + segmentNoLabel, true, "ACCEPTED");
        acknowledgements.put(requestId, ack);
        log.info("[segment-gateway] segment={} requestId={} ack={}", segmentNoLabel, requestId, ack);
        return ack;
    }
}
