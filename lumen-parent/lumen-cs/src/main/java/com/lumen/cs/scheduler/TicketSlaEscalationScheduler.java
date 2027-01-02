package com.lumen.cs.scheduler;

import com.lumen.cs.service.TicketSlaService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 工单 SLA 升级扫描调度器（4.66）——与 4.2 的 {@link SlaEscalationScheduler}
 * （派送异常）平行，作用对象是 CRM 工单。默认每 5 分钟，间隔可用
 * {@code lumen.cs.ticket-sla-scan-interval-ms} 覆盖；tick 异常吞掉不污染下个 tick。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TicketSlaEscalationScheduler {

    private final TicketSlaService ticketSlaService;

    @Scheduled(
        fixedDelayString = "${lumen.cs.ticket-sla-scan-interval-ms:300000}",
        initialDelay = 90_000
    )
    public void tick() {
        try {
            ticketSlaService.scan();
        } catch (Exception e) {
            log.error("Ticket SLA escalation scan failed", e);
        }
    }
}
