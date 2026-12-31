package com.lumen.notification.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 通知到期重试扫描（4.57）：调度器仅负责触发，跨租户扫描由 service.retryDue 完成. */
@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationRetryScheduler {

    private final NotificationMessageService messageService;

    @Scheduled(fixedDelayString = "${lumen.notification.retry-scan-ms:30000}")
    public void scheduledRetry() {
        try {
            int n = messageService.retryDue();
            if (n > 0) {
                log.info("通知重试扫描处理 {} 条", n);
            }
        } catch (Exception ex) {
            log.warn("通知重试扫描失败: {}", ex.getMessage());
        }
    }
}
