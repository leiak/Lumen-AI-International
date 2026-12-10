package com.lumen.tracking.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.tracking.entity.ExceptionEvent;
import com.lumen.tracking.event.TrackingEvent;
import com.lumen.tracking.mapper.ExceptionEventMapper;
import com.lumen.tracking.service.impl.ExceptionServiceImpl;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/** 异常首响/解决 SLA 超时扫描：CAS 升级并发布事件；单行失败不阻断. */
@Slf4j
@Component
@RequiredArgsConstructor
public class ExceptionSlaScanner {

    private static final List<Long> DEFAULT_TENANTS = List.of(1L);

    private final ExceptionEventMapper mapper;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;

    @Scheduled(fixedDelayString = "${tracking.exception.scan-ms:300000}")
    public void scheduledScan() {
        scan();
    }

    /** IT 以「调度线程」口径直接调用：进入前保存上下文，方法内部逐租户设置并恢复. */
    @Transactional
    public int scan() {
        Long saved = TenantContext.get();
        int total = 0;
        try {
            for (Long tenant : DEFAULT_TENANTS) {
                TenantContext.set(tenant);
                total += scanTenant(tenant);
            }
        } finally {
            if (saved == null) {
                TenantContext.clear();
            } else {
                TenantContext.set(saved);
            }
        }
        return total;
    }

    private int scanTenant(Long tenantId) {
        LocalDateTime now = LocalDateTime.now();
        List<ExceptionEvent> candidates = mapper.selectList(new LambdaQueryWrapper<ExceptionEvent>()
                .eq(ExceptionEvent::getTenantId, tenantId)
                .in(ExceptionEvent::getStatus,
                        List.of(ExceptionServiceImpl.PENDING, ExceptionServiceImpl.PROCESSING,
                                ExceptionServiceImpl.ESCALATED))
                .and(w -> w
                        .isNull(ExceptionEvent::getFirstRespondedAt)
                        .lt(ExceptionEvent::getSlaFirstResponseAt, now)
                        .or()
                        .isNull(ExceptionEvent::getResolvedAt)
                        .lt(ExceptionEvent::getSlaResolveAt, now)));
        int count = 0;
        for (ExceptionEvent row : candidates) {
            try {
                String from = row.getStatus();
                stateMachineEngine.assertTransition(ExceptionServiceImpl.SM_EXCEPTION, from,
                        ExceptionServiceImpl.ESCALATED);
                row.setStatus(ExceptionServiceImpl.ESCALATED);
                row.setEscalatedLevel((row.getEscalatedLevel() == null ? 0 : row.getEscalatedLevel()) + 1);
                if (mapper.update(null, new LambdaUpdateWrapper<ExceptionEvent>()
                        .eq(ExceptionEvent::getId, row.getId())
                        .eq(ExceptionEvent::getStatus, from)
                        .set(ExceptionEvent::getStatus, ExceptionServiceImpl.ESCALATED)
                        .set(ExceptionEvent::getEscalatedLevel, row.getEscalatedLevel())) > 0) {
                    eventBus.publish(TrackingEvent.of(
                            TrackingEvent.EXCEPTION_ESCALATED, tenantId, row.getId(),
                            row.getOrderId(), null, "SLA_TIMEOUT"));
                    count++;
                }
            } catch (RuntimeException e) {
                log.warn("异常 SLA 升级失败, exceptionId={}", row.getId(), e);
            }
        }
        return count;
    }
}
