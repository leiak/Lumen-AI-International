package com.lumen.notification.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 4.57 通知到期重试调度器单测：转调 retryDue、异常吞掉不冒泡. */
@ExtendWith(MockitoExtension.class)
class NotificationRetrySchedulerTest {

    @Mock private NotificationMessageService messageService;

    @Test
    @DisplayName("scheduledRetry 委托 messageService.retryDue()")
    void scheduledRetry_delegates() {
        when(messageService.retryDue()).thenReturn(2);
        NotificationRetryScheduler scheduler = new NotificationRetryScheduler(messageService);

        scheduler.scheduledRetry();

        verify(messageService).retryDue();
    }

    @Test
    @DisplayName("scheduledRetry 吞掉异常不冒泡（调度线程安全）")
    void scheduledRetry_swallowsException() {
        when(messageService.retryDue()).thenThrow(new RuntimeException("db down"));
        NotificationRetryScheduler scheduler = new NotificationRetryScheduler(messageService);

        assertThatCode(scheduler::scheduledRetry).doesNotThrowAnyException();
    }
}
