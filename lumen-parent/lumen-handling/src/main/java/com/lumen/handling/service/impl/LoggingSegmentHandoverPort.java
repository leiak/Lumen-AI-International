package com.lumen.handling.service.impl;

import com.lumen.handling.service.SegmentHandoverPort;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** 段交接回调日志桩：生产环境可由 4.17 桥接实现替换. */
@Slf4j
@Component
public class LoggingSegmentHandoverPort implements SegmentHandoverPort {
    @Override
    public void onTransferred(Long tenantId, Long orderId, Long fromSegmentId,
                              Long toSegmentId, String docNo) {
        log.info("[segment-handover-port] tenant={} order={} from={} to={} doc={}",
                tenantId, orderId, fromSegmentId, toSegmentId, docNo);
    }
}
