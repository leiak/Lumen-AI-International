package com.lumen.extension.outbox;

import com.lumen.extension.outbox.events.CountryStateChangedEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OutboxDispatcherTest {

    private static final String COUNTRY_PAYLOAD =
            "{\"eventId\":\"evt-1\",\"tenantId\":1,\"countryId\":1,"
            + "\"oldState\":\"DRAFT\",\"newState\":\"ACTIVE\",\"operatorId\":1}";

    private EventOutboxMapper mapper;
    private ApplicationEventPublisher publisher;
    private OutboxProperties props;
    private ThreadPoolTaskExecutor executor;
    private OutboxDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        mapper = mock(EventOutboxMapper.class);
        publisher = mock(ApplicationEventPublisher.class);
        props = new OutboxProperties();
        executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(32);
        executor.initialize();
        dispatcher = new OutboxDispatcher(
                mapper, publisher, props, List.of(), executor, new NoopTxManager());
    }

    @AfterEach
    void tearDown() {
        executor.shutdown();
    }

    private EventOutbox pendingRow(long id, String eventType, String payload,
                                    int retryCount, int maxRetries) {
        EventOutbox row = new EventOutbox();
        row.setId(id);
        row.setEventId("evt-" + id);
        row.setEventType(eventType);
        row.setAggregateType("SysCountry");
        row.setAggregateId("1");
        row.setPayload(payload);
        row.setStatus(OutboxStatus.PENDING.name());
        row.setRetryCount(retryCount);
        row.setMaxRetries(maxRetries);
        row.setNextRetryAt(LocalDateTime.now());
        return row;
    }

    @Test
    void dispatch_marksRowDone_whenConsumerSucceeds() {
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(1L)).thenReturn(1);
        // markDone 的 rowsAffected = 1 ⇒ 行确实被标成 DONE（默认的 mock 返回 0
        // 会让 dispatcher 走「行已被回收 → 记账作废」分支，测不到 DONE 这条路）
        when(mapper.markDone(anyLong(), any(LocalDateTime.class))).thenReturn(1);

        dispatcher.dispatch();

        verify(publisher).publishEvent(any(CountryStateChangedEvent.class));
        verify(mapper).markDone(eq(1L), any(LocalDateTime.class));
        verify(mapper, never()).markFailed(anyLong(), anyString(), anyInt(), any(), any());
    }

    @Test
    void dispatch_skipsRow_whenClaimLost() {
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        // rowsAffected == 0 ⇒ 这一行已经被别的 dispatcher 抢走了
        when(mapper.claimForProcessing(1L)).thenReturn(0);

        dispatcher.dispatch();

        verify(publisher, never()).publishEvent(ArgumentMatchers.<Object>any());
        verify(mapper, never()).markDone(anyLong(), any());
        verify(mapper, never()).markFailed(anyLong(), anyString(), anyInt(), any(), any());
    }

    @Test
    void dispatch_marksPendingWithBackoff_whenConsumerThrows() {
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(1L)).thenReturn(1);
        doThrow(new IllegalStateException("boom"))
                .when(publisher).publishEvent(ArgumentMatchers.<Object>any());

        dispatcher.dispatch();

        ArgumentCaptor<LocalDateTime> nextAt = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(mapper).markFailed(eq(1L), eq(OutboxStatus.PENDING.name()), eq(1),
                contains("boom"), nextAt.capture());
        // 退避表: 第 1 次失败 ⇒ +30s
        assertThat(nextAt.getValue())
                .isBetween(LocalDateTime.now().plusSeconds(25), LocalDateTime.now().plusSeconds(35));
    }

    @Test
    void dispatch_appliesLongerBackoff_onSecondFailure() {
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 1, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(1L)).thenReturn(1);
        doThrow(new IllegalStateException("boom"))
                .when(publisher).publishEvent(ArgumentMatchers.<Object>any());

        dispatcher.dispatch();

        ArgumentCaptor<LocalDateTime> nextAt = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(mapper).markFailed(eq(1L), eq(OutboxStatus.PENDING.name()), eq(2),
                contains("boom"), nextAt.capture());
        // 退避表: 第 2 次失败 ⇒ +120s
        assertThat(nextAt.getValue())
                .isBetween(LocalDateTime.now().plusSeconds(115), LocalDateTime.now().plusSeconds(125));
    }

    @Test
    void dispatch_marksDeadLetter_whenRetriesExhausted() {
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 2, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(1L)).thenReturn(1);
        doThrow(new IllegalStateException("boom"))
                .when(publisher).publishEvent(ArgumentMatchers.<Object>any());

        dispatcher.dispatch();

        verify(mapper).markFailed(eq(1L), eq(OutboxStatus.DEAD_LETTER.name()), eq(3),
                contains("boom"), any(LocalDateTime.class));
        verify(mapper, never()).markDone(anyLong(), any());
    }

    @Test
    void dispatch_recordsFailure_withoutPublishing_whenEventTypeUnknown() {
        EventOutbox row = pendingRow(1L, "totally.unknown.type", "{}", 0, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(1L)).thenReturn(1);

        dispatcher.dispatch();

        // 毒丸消息: 事件类型没注册 ⇒ 根本不进消费阶段
        verify(publisher, never()).publishEvent(ArgumentMatchers.<Object>any());
        verify(mapper).markFailed(eq(1L), eq(OutboxStatus.PENDING.name()), eq(1),
                contains("Unknown event type"), any(LocalDateTime.class));
    }

    @Test
    void dispatch_usesJvmClock_forCandidateQuery() {
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(1L)).thenReturn(1);

        dispatcher.dispatch();

        ArgumentCaptor<LocalDateTime> now = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(mapper).selectPendingBatch(anyInt(), now.capture());
        // 候选查询的 now 必须是 JVM 时钟 (不是 DB 的 NOW()) ⇒ 与 next_retry_at 的写侧同源
        assertThat(now.getValue())
                .isBetween(LocalDateTime.now().minusSeconds(5), LocalDateTime.now().plusSeconds(5));
    }

    @Test
    void dispatch_doesNotDoubleAccount_whenRowMovedAwayBeforeMarkDone() {
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(1L)).thenReturn(1);
        // 行已被回收（退回 PENDING 并被别人重新认领）或已软删 ⇒ markDone 影响 0 行
        when(mapper.markDone(anyLong(), any(LocalDateTime.class))).thenReturn(0);

        dispatcher.dispatch();

        // 记账作废 ⇒ **不能**再记一次失败（会重复计数 / 重复记账）
        verify(mapper, never()).markFailed(anyLong(), anyString(), anyInt(), any(), any());
    }

    @Test
    void dispatch_accountsFailureOnlyOnce_whenMarkFailedAffectsNoRow() {
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(1L)).thenReturn(1);
        doThrow(new IllegalStateException("boom"))
                .when(publisher).publishEvent(ArgumentMatchers.<Object>any());
        // 行已被回收或软删 ⇒ markFailed 影响 0 行
        when(mapper.markFailed(anyLong(), anyString(), anyInt(), any(), any())).thenReturn(0);

        dispatcher.dispatch();

        // 只记一次 —— 行已被回收时第二次记账会重复计数
        verify(mapper, times(1)).markFailed(anyLong(), anyString(), anyInt(), any(), any());
    }

    // ------------------------------------------------------------------
    // 4.9 代码质量修复轮: 「一次都没跑」的任务不许被记成一次失败。
    //
    // 背景: ThreadPoolExecutor 的 execute() 在「队列没满」时**不涨池**
    // ⇒ 生产配置 (core=2 / max=8 / queue=200) 的有效并发度是 **2**, 不是 8。
    // 原实现把整批一次性提交进去 ⇒ 大部分任务排在队列里一次都没跑过,
    // 却在 30s 预算耗尽时被 cancel + 记一次失败 ⇒ 连续 3 轮就把事件推进死信。
    // ------------------------------------------------------------------

    /**
     * 用例 1 —— 任务<b>一次都没跑</b>（排在队列里轮不到）⇒ 不许记一次失败。
     *
     * <p>做法: 自己建一个 {@code core=1} 的 executor, <b>预先</b>提交一个阻塞任务
     * 占住唯一的 worker ⇒ dispatcher 提交的任务只能排在它后面 ⇒ 永远轮不到。
     */
    @Test
    void dispatch_doesNotCountAttempt_whenConsumerNeverStarted() {
        ThreadPoolTaskExecutor blocking = new ThreadPoolTaskExecutor();
        blocking.setCorePoolSize(1);
        blocking.setMaxPoolSize(1);
        blocking.setQueueCapacity(100);
        blocking.initialize();
        CountDownLatch release = new CountDownLatch(1);
        blocking.submit(() -> {
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        try {
            props.setDispatchTimeoutMs(200);
            // 重新装配 dispatcher —— 用这个「被占满」的 executor
            OutboxDispatcher blocked = new OutboxDispatcher(
                    mapper, publisher, props, List.of(), blocking, new NoopTxManager());
            EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
            when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
            when(mapper.claimForProcessing(1L)).thenReturn(1);
            when(mapper.markFailed(anyLong(), anyString(), anyInt(), any(), any())).thenReturn(1);

            blocked.dispatch();

            // 一次都没消费 ⇒ **不记一次失败**: retry_count 保持 0, 退回 PENDING
            verify(mapper).markFailed(eq(1L), eq(OutboxStatus.PENDING.name()), eq(0),
                    any(), any(LocalDateTime.class));
            verify(publisher, never()).publishEvent(ArgumentMatchers.<Object>any());
            verify(mapper, never()).markDone(anyLong(), any());
        } finally {
            release.countDown();
            blocking.shutdown();
        }
    }

    /**
     * 用例 2 —— 任务<b>已经在跑</b>但超时 ⇒ 照常记一次失败（retry_count + 1）。
     */
    @Test
    void dispatch_countsFailure_whenConsumerStartedButTimedOut() {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(inv -> {
            entered.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return null;
        }).when(publisher).publishEvent(ArgumentMatchers.<Object>any());
        props.setDispatchTimeoutMs(200);
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(1L)).thenReturn(1);
        try {
            dispatcher.dispatch();
        } finally {
            release.countDown();
        }

        // 消费确实开跑了（任务体的 CAS QUEUED->RUNNING 已经发生）
        assertThat(entered.getCount()).isZero();
        // 已经在跑 ⇒ 超时**照常记一次失败**: retry_count 0 -> 1
        verify(mapper).markFailed(eq(1L), eq(OutboxStatus.PENDING.name()), eq(1),
                contains("timeout"), any(LocalDateTime.class));
        verify(mapper, never()).markDone(anyLong(), any());
    }

    /**
     * 用例 3 —— 在飞任务数上限 = 线程池的 <b>core</b> 线程数 ⇒ 候选 5 行只认领 2 行。
     *
     * <p>共享 executor 的 {@code core=2}（{@code max=4 / queue=32}）⇒ 在飞上限 = 2。
     */
    @Test
    void dispatch_claimsOnlyUpToCorePoolSize_atOnce() {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(inv -> {
            entered.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return null;
        }).when(publisher).publishEvent(ArgumentMatchers.<Object>any());
        props.setDispatchTimeoutMs(200);
        List<EventOutbox> rows = List.of(
                pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3),
                pendingRow(2L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3),
                pendingRow(3L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3),
                pendingRow(4L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3),
                pendingRow(5L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3));
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(rows);
        when(mapper.claimForProcessing(anyLong())).thenReturn(1);
        try {
            dispatcher.dispatch();
        } finally {
            release.countDown();
        }

        // 只认领了 2 行 ⇒ 其余 3 行保持 PENDING（既没被认领, 也不会被误记成失败）
        verify(mapper, times(2)).claimForProcessing(anyLong());
        verify(mapper, never()).claimForProcessing(3L);
        verify(mapper, never()).claimForProcessing(4L);
        verify(mapper, never()).claimForProcessing(5L);
    }

    /**
     * 用例 4 —— executor 拒收（{@link java.util.concurrent.RejectedExecutionException}）
     * ⇒ 任务一次都没跑 ⇒ 原样退回 PENDING, <b>不</b>记一次失败。
     */
    @Test
    void dispatch_releasesRowWithoutAttempt_whenExecutorRejects() {
        // executor 已关 ⇒ submit 抛 RejectedExecutionException
        executor.shutdown();
        props.setDispatchTimeoutMs(200);
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(1L)).thenReturn(1);

        dispatcher.dispatch();

        verify(mapper).markFailed(eq(1L), eq(OutboxStatus.PENDING.name()), eq(0),
                any(), any(LocalDateTime.class));
        verify(publisher, never()).publishEvent(ArgumentMatchers.<Object>any());
    }
}
