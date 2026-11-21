package com.lumen.extension.outbox;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OutboxStaleProcessingReaperTest {

    @Test
    void constructor_rejectsProcessingTimeoutNotGreaterThanDispatchTimeout() {
        OutboxProperties props = new OutboxProperties();
        props.setDispatchTimeoutMs(30_000);
        props.setProcessingTimeoutMs(30_000);

        assertThatThrownBy(() -> new OutboxStaleProcessingReaper(
                mock(EventOutboxMapper.class), props, new NoopTxManager()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("processing-timeout-ms");
    }

    @Test
    void reclaim_callsMapperWithTimeoutSeconds() {
        EventOutboxMapper mapper = mock(EventOutboxMapper.class);
        when(mapper.reclaimStaleProcessing(any(LocalDateTime.class), anyInt())).thenReturn(2);

        OutboxStaleProcessingReaper reaper = new OutboxStaleProcessingReaper(
                mapper, new OutboxProperties(), new NoopTxManager());

        reaper.reclaimStaleProcessing();

        // processing-timeout-ms 默认 120000 ⇒ 120 秒
        verify(mapper).reclaimStaleProcessing(any(LocalDateTime.class), eq(120));
    }

    @Test
    void reclaim_roundsTimeoutUp_soThresholdStaysAboveDispatchTimeout() {
        EventOutboxMapper mapper = mock(EventOutboxMapper.class);
        OutboxProperties props = new OutboxProperties();
        props.setDispatchTimeoutMs(30_000);
        props.setProcessingTimeoutMs(30_500);   // 30500ms ⇒ 向下取整会变成 30s == dispatch 超时

        OutboxStaleProcessingReaper reaper = new OutboxStaleProcessingReaper(
                mapper, props, new NoopTxManager());

        reaper.reclaimStaleProcessing();

        // 必须向上取整成 31 秒, 不能是 30 秒
        verify(mapper).reclaimStaleProcessing(any(LocalDateTime.class), eq(31));
    }

    @Test
    void scheduledReclaim_isNoop_whenOutboxDisabled() {
        EventOutboxMapper mapper = mock(EventOutboxMapper.class);
        OutboxProperties props = new OutboxProperties();
        props.setEnabled(false);

        OutboxStaleProcessingReaper reaper = new OutboxStaleProcessingReaper(
                mapper, props, new NoopTxManager());

        reaper.scheduledReclaim();

        // enabled=false 只关后台轮询 ⇒ 后台入口不许碰表
        verify(mapper, never()).reclaimStaleProcessing(any(LocalDateTime.class), anyInt());
    }

    @Test
    void scheduledReclaim_reclaims_whenOutboxEnabled() {
        EventOutboxMapper mapper = mock(EventOutboxMapper.class);
        when(mapper.reclaimStaleProcessing(any(LocalDateTime.class), anyInt())).thenReturn(1);

        OutboxStaleProcessingReaper reaper = new OutboxStaleProcessingReaper(
                mapper, new OutboxProperties(), new NoopTxManager());

        reaper.scheduledReclaim();

        verify(mapper).reclaimStaleProcessing(any(LocalDateTime.class), eq(120));
    }
}
