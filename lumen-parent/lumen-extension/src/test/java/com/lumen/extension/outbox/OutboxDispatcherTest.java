package com.lumen.extension.outbox;

import com.lumen.extension.outbox.events.CountryStateChangedEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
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
        // version 列是 INT NOT NULL DEFAULT 0 ⇒ 新行版本就是 0（认领时会 +1）
        row.setVersion(0);
        return row;
    }

    @Test
    void dispatch_marksRowDone_whenConsumerSucceeds() {
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(1L, 0)).thenReturn(1);
        // markDone 的 rowsAffected = 1 ⇒ 行确实被标成 DONE（默认的 mock 返回 0
        // 会让 dispatcher 走「行已被回收 → 记账作废」分支，测不到 DONE 这条路）
        when(mapper.markDone(anyLong(), any(), any(LocalDateTime.class))).thenReturn(1);

        dispatcher.dispatch();

        verify(publisher).publishEvent(any(CountryStateChangedEvent.class));
        verify(mapper).markDone(eq(1L), any(), any(LocalDateTime.class));
        verify(mapper, never()).markFailed(anyLong(), any(), any(), anyInt(), any(), any());
    }

    @Test
    void dispatch_skipsRow_whenClaimLost() {
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        // rowsAffected == 0 ⇒ 这一行已经被别的 dispatcher 抢走了
        when(mapper.claimForProcessing(1L, 0)).thenReturn(0);

        dispatcher.dispatch();

        verify(publisher, never()).publishEvent(ArgumentMatchers.<Object>any());
        verify(mapper, never()).markDone(anyLong(), any(), any());
        verify(mapper, never()).markFailed(anyLong(), any(), any(), anyInt(), any(), any());
    }

    @Test
    void dispatch_marksPendingWithBackoff_whenConsumerThrows() {
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(1L, 0)).thenReturn(1);
        doThrow(new IllegalStateException("boom"))
                .when(publisher).publishEvent(ArgumentMatchers.<Object>any());

        dispatcher.dispatch();

        ArgumentCaptor<LocalDateTime> nextAt = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(mapper).markFailed(eq(1L), any(), eq(OutboxStatus.PENDING.name()), eq(1),
                contains("boom"), nextAt.capture());
        // 退避表: 第 1 次失败 ⇒ +30s
        assertThat(nextAt.getValue())
                .isBetween(LocalDateTime.now().plusSeconds(25), LocalDateTime.now().plusSeconds(35));
    }

    @Test
    void dispatch_appliesLongerBackoff_onSecondFailure() {
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 1, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(1L, 0)).thenReturn(1);
        doThrow(new IllegalStateException("boom"))
                .when(publisher).publishEvent(ArgumentMatchers.<Object>any());

        dispatcher.dispatch();

        ArgumentCaptor<LocalDateTime> nextAt = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(mapper).markFailed(eq(1L), any(), eq(OutboxStatus.PENDING.name()), eq(2),
                contains("boom"), nextAt.capture());
        // 退避表: 第 2 次失败 ⇒ +120s
        assertThat(nextAt.getValue())
                .isBetween(LocalDateTime.now().plusSeconds(115), LocalDateTime.now().plusSeconds(125));
    }

    @Test
    void dispatch_marksDeadLetter_whenRetriesExhausted() {
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 2, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(1L, 0)).thenReturn(1);
        doThrow(new IllegalStateException("boom"))
                .when(publisher).publishEvent(ArgumentMatchers.<Object>any());

        dispatcher.dispatch();

        verify(mapper).markFailed(eq(1L), any(), eq(OutboxStatus.DEAD_LETTER.name()), eq(3),
                contains("boom"), any(LocalDateTime.class));
        verify(mapper, never()).markDone(anyLong(), any(), any());
    }

    @Test
    void dispatch_recordsFailure_withoutPublishing_whenEventTypeUnknown() {
        EventOutbox row = pendingRow(1L, "totally.unknown.type", "{}", 0, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(1L, 0)).thenReturn(1);

        dispatcher.dispatch();

        // 毒丸消息: 事件类型没注册 ⇒ 根本不进消费阶段
        verify(publisher, never()).publishEvent(ArgumentMatchers.<Object>any());
        verify(mapper).markFailed(eq(1L), any(), eq(OutboxStatus.PENDING.name()), eq(1),
                contains("Unknown event type"), any(LocalDateTime.class));
    }

    @Test
    void dispatch_usesJvmClock_forCandidateQuery() {
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(1L, 0)).thenReturn(1);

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
        when(mapper.claimForProcessing(1L, 0)).thenReturn(1);
        // 行已被回收（退回 PENDING 并被别人重新认领）或已软删 ⇒ markDone 影响 0 行
        when(mapper.markDone(anyLong(), any(), any(LocalDateTime.class))).thenReturn(0);

        dispatcher.dispatch();

        // 记账作废 ⇒ **不能**再记一次失败（会重复计数 / 重复记账）
        verify(mapper, never()).markFailed(anyLong(), any(), any(), anyInt(), any(), any());
    }

    @Test
    void dispatch_accountsFailureOnlyOnce_whenMarkFailedAffectsNoRow() {
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(1L, 0)).thenReturn(1);
        doThrow(new IllegalStateException("boom"))
                .when(publisher).publishEvent(ArgumentMatchers.<Object>any());
        // 行已被回收或软删 ⇒ markFailed 影响 0 行
        when(mapper.markFailed(anyLong(), any(), any(), anyInt(), any(), any())).thenReturn(0);

        dispatcher.dispatch();

        // 只记一次 —— 行已被回收时第二次记账会重复计数
        verify(mapper, times(1)).markFailed(anyLong(), any(), any(), anyInt(), any(), any());
    }

    // ------------------------------------------------------------------
    // 4.9 代码质量修复轮: 「一次都没跑」的任务不许被记成一次失败。
    //
    // 背景: ThreadPoolExecutor 的 execute() 在「队列没满」时**不涨池**
    // ⇒ 生产配置 (core=2 / max=8 / queue=200) 的有效并发度是 **2**, 不是 8。
    // 原实现把整批一次性提交进去 ⇒ 大部分任务排在队列里一次都没跑过,
    // 却在 30s 预算耗尽时被 cancel + 记一次失败 ⇒ 连续 3 轮（那一行的 max_retries = 3）
    // 就把事件推进死信。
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
            when(mapper.claimForProcessing(1L, 0)).thenReturn(1);
            when(mapper.markFailed(anyLong(), any(), any(), anyInt(), any(), any())).thenReturn(1);

            blocked.dispatch();

            // 一次都没消费 ⇒ **不记一次失败**: retry_count 保持 0, 退回 PENDING
            verify(mapper).markFailed(eq(1L), any(), eq(OutboxStatus.PENDING.name()), eq(0),
                    any(), any(LocalDateTime.class));
            verify(publisher, never()).publishEvent(ArgumentMatchers.<Object>any());
            verify(mapper, never()).markDone(anyLong(), any(), any());
        } finally {
            release.countDown();
            blocking.shutdown();
        }
    }

    /**
     * 用例 2 —— 任务<b>已经在跑</b>但超时 ⇒ 照常记一次失败（retry_count + 1）。
     *
     * <p>⚠ 新语义下「被中断后<b>正常返回</b>」的消费者会被记成 <b>DONE</b>
     * （消费方跑完了 ⇒ 不重投 ⇒ 避免「消费成功了却被记失败 ⇒ 重复消费」）
     * ⇒ 要测「跑了并失败 ⇒ 记一次失败」, 必须让消费方在<b>被中断时抛异常</b>。
     *
     * <p>超时预算取 <b>3000ms</b>（不是 1000ms）—— 1000ms 在负载高的机器上会 flake:
     * 任务体可能还没被 worker 取走, 于是走「一次都没跑」那条路而不是超时路径
     * ⇒ {@code retryCount} 是 0 而不是 1 ⇒ 断言失败。
     */
    @Test
    void dispatch_countsFailure_whenConsumerStartedThenFailed() {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(inv -> {
            entered.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                // 被 dispatcher 中断 ⇒ 消费**真的**失败了 ⇒ 应当记一次失败
                throw new IllegalStateException("boom");
            }
            return null;
        }).when(publisher).publishEvent(ArgumentMatchers.<Object>any());
        props.setDispatchTimeoutMs(3000);
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(1L, 0)).thenReturn(1);
        try {
            dispatcher.dispatch();
        } finally {
            release.countDown();
        }

        // 消费确实开跑了（任务体的 CAS QUEUED->RUNNING 已经发生）
        assertThat(entered.getCount()).isZero();
        // 已经在跑**且失败** ⇒ 照常记一次失败: retry_count 0 -> 1
        verify(mapper).markFailed(eq(1L), any(), eq(OutboxStatus.PENDING.name()), eq(1),
                contains("boom"), any(LocalDateTime.class));
        verify(mapper, never()).markDone(anyLong(), any(), any());
    }

    /**
     * 用例 3 —— 在飞任务数上限 = 线程池的 <b>core</b> 线程数 ⇒ 候选 5 行只认领 2 行。
     *
     * <p>共享 executor 的 {@code core=2}（{@code max=4 / queue=32}）⇒ 在飞上限 = 2。
     *
     * <p>认领预算取 <b>1000ms</b>（不是 200ms）—— 两次认领之间若停顿 &gt;200ms
     * 就只会认领 1 次 ⇒ {@code verify(times(2))} 失败。
     * 认领数上限仍由 {@code maxInflight=2} 决定, 不受这个预算影响。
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
        props.setDispatchTimeoutMs(1000);
        List<EventOutbox> rows = List.of(
                pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3),
                pendingRow(2L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3),
                pendingRow(3L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3),
                pendingRow(4L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3),
                pendingRow(5L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3));
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(rows);
        when(mapper.claimForProcessing(anyLong(), any())).thenReturn(1);
        try {
            dispatcher.dispatch();
        } finally {
            release.countDown();
        }

        // 只认领了 2 行 ⇒ 其余 3 行保持 PENDING（既没被认领, 也不会被误记成失败）
        verify(mapper, times(2)).claimForProcessing(anyLong(), any());
        verify(mapper, never()).claimForProcessing(eq(3L), any());
        verify(mapper, never()).claimForProcessing(eq(4L), any());
        verify(mapper, never()).claimForProcessing(eq(5L), any());
        // 没被认领的 3 行**也没有**被记成失败（否则 3 轮就被推进死信 ⇒ 丢事件）
        verify(mapper, never()).markFailed(eq(3L), any(), any(), anyInt(), any(), any());
        verify(mapper, never()).markFailed(eq(4L), any(), any(), anyInt(), any(), any());
        verify(mapper, never()).markFailed(eq(5L), any(), any(), anyInt(), any(), any());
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
        when(mapper.claimForProcessing(1L, 0)).thenReturn(1);

        dispatcher.dispatch();

        verify(mapper).markFailed(eq(1L), any(), eq(OutboxStatus.PENDING.name()), eq(0),
                any(), any(LocalDateTime.class));
        verify(publisher, never()).publishEvent(ArgumentMatchers.<Object>any());
    }

    // ------------------------------------------------------------------
    // 4.9 第二轮代码质量修复: 超时路径按「真实结果」记账。
    //
    // 这 3 条用例靠真实线程时序**造不出来**（要恰好在「isDone 检查之后、
    // cancel 之前」跑完 / 要让消费方在宽限期内**不**退出）⇒ 直接打桩
    // {@link OutboxDispatcher.DeliveryTask} 调用包级可见的
    // {@link OutboxDispatcher#expire(OutboxDispatcher.DeliveryTask)}。
    // ------------------------------------------------------------------

    /**
     * 用例 5 —— 任务在超时边界<b>刚好跑完</b> ⇒ <b>必须按成功记账</b>（记 DONE）, 不能记失败。
     *
     * <p>这条路径靠真实线程时序<b>造不出来</b> ⇒ 直接打桩 {@link OutboxDispatcher.DeliveryTask}
     * 调用包级可见的 {@link OutboxDispatcher#expire(OutboxDispatcher.DeliveryTask)}。
     */
    @Test
    void expire_marksDone_whenConsumerFinishedRightAtTimeout() {
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        OutboxDispatcher.DeliveryTask task = new OutboxDispatcher.DeliveryTask(row, 0);
        Future<?> stub = mock(Future.class);
        // ⚠ 实现**不再**看 isDone（cancel(true) 之后它立刻就是 true, 回答不了
        //   「消费方到底跑完没有」）⇒ 这里把它固化成一条断言。
        task.future = stub;
        task.tryStart();            // 任务体已经开跑
        task.finished.countDown();  // 任务体已经成功退出

        dispatcher.expire(task);

        verify(mapper).markDone(eq(1L), any(), any(LocalDateTime.class));
        verify(mapper, never()).markFailed(anyLong(), any(), any(), anyInt(), any(), any());
        verify(stub, never()).isDone();
    }

    /**
     * 用例 6 —— 任务体<b>还没开始</b>就到期 ⇒ 取消它 ⇒ 原样退回 PENDING, <b>不计失败</b>。
     */
    @Test
    void expire_releasesRowWithoutAttempt_whenTaskNeverStarted() {
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        OutboxDispatcher.DeliveryTask task = new OutboxDispatcher.DeliveryTask(row, 0);
        Future<?> stub = mock(Future.class);
        task.future = stub;

        dispatcher.expire(task);

        verify(stub).cancel(false);
        verify(mapper).markFailed(eq(1L), any(), eq(OutboxStatus.PENDING.name()), eq(0),
                any(), any(LocalDateTime.class));
        verify(mapper, never()).markDone(anyLong(), any(), any());
    }

    /**
     * 用例 7 —— 消费方<b>不理会中断</b>（宽限期内没退出）⇒ <b>不动这一行</b>
     * ⇒ 留在 PROCESSING, 由回收任务判龄后重投。
     */
    @Test
    void expire_leavesRowProcessing_whenConsumerIgnoresInterrupt() {
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        OutboxDispatcher.DeliveryTask task = new OutboxDispatcher.DeliveryTask(row, 0);
        Future<?> stub = mock(Future.class);
        task.future = stub;
        task.tryStart();   // 已经在跑, 但不会退出

        dispatcher.expire(task);

        verify(stub).cancel(true);
        // **既不记成功也不记失败** —— 留在 PROCESSING
        verify(mapper, never()).markDone(anyLong(), any(), any());
        verify(mapper, never()).markFailed(anyLong(), any(), any(), anyInt(), any(), any());
    }

    // ------------------------------------------------------------------
    // 4.9 代码质量修复轮五 (round 5):
    // ① 认领带乐观版本闸 ⇒ 手里握着陈旧快照的 dispatcher 认领不到;
    // ② dispatch() 中途抛异常 ⇒ 在飞任务不许被遗弃在 PROCESSING。
    // ------------------------------------------------------------------

    /**
     * 用例 A —— 认领必须带<b>乐观版本闸</b> ⇒ 手里握着陈旧快照的 dispatcher
     * 认领不到这一行 ⇒ 不会用陈旧的 {@code retry_count} 覆盖新值。
     *
     * <p>⚠ 本用例<b>不覆盖 SQL 语义</b> —— 把 {@code claimForProcessing} 的 WHERE 改回
     * 「只有 status='PENDING'」这条用例照样绿。认领/记账的<b>版本闸</b>由
     * {@code OutboxVersionGuardIT}（跑真 MySQL）覆盖。
     */
    @Test
    void dispatch_claimsWithVersionGuard() {
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        row.setVersion(7);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(eq(1L), eq(Integer.valueOf(7)))).thenReturn(1);

        dispatcher.dispatch();

        verify(mapper).claimForProcessing(eq(1L), eq(Integer.valueOf(7)));
    }

    /**
     * 用例 B —— {@code dispatch()} 中途抛异常（DB 抖动）⇒ 在飞任务**不许被遗弃**:
     * 它们已经被认领成 PROCESSING 了 ⇒ 不结算就会停在 PROCESSING ⇒
     * 回收器判龄后重投 ⇒ **重复投递**（哪怕第一次消费已经成功）。
     */
    @Test
    void dispatch_accountsInflightTask_whenDispatchThrows() {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(inv -> {
            entered.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("boom");
            }
            return null;
        }).when(publisher).publishEvent(ArgumentMatchers.<Object>any());

        EventOutbox row1 = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        EventOutbox row2 = pendingRow(2L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class)))
                .thenReturn(List.of(row1, row2));
        // 第 1 行认领成功; 第 2 行认领时 DB 抛异常
        when(mapper.claimForProcessing(eq(1L), any())).thenReturn(1);
        when(mapper.claimForProcessing(eq(2L), any())).thenAnswer(inv -> {
            // 等第 1 行的消费方真的开跑了 ⇒ 保证它在飞
            // 预算放宽到 5s (4.9 round 6): 2s 在负载高的机器上可能不够 ⇒
            // 消费方还没被 worker 取走 ⇒ dispatcher 的 expire() 会走「一次都没跑」
            // 那一支 ⇒ 记账变成 (retry_count=0, "dispatch budget exhausted ...")
            // ⇒ 下面断言里的 eq(1) 与 contains("boom") **同时**不成立
            // ⇒ 失败会以「retry_count 是 0 而不是 1」这种看不懂的形式出现。
            entered.await(5, TimeUnit.SECONDS);
            throw new IllegalStateException("db down");
        });

        try {
            assertThatThrownBy(() -> dispatcher.dispatch())
                    .isInstanceOf(IllegalStateException.class);
        } finally {
            release.countDown();
            // 前置断言: 消费方必须**真的**开跑了 —— 否则本用例走的是「一次都没跑」
            // 那一支, 下面的断言不成立（而且失败信息会误导）。
            assertThat(entered.getCount())
                    .as("消费方必须真的开跑了 —— 否则本用例走的是「一次都没跑」那一支, 断言不成立")
                    .isZero();
        }

        // 第 1 行**被结算了**（既没被遗弃在 PROCESSING, 也没被静默丢掉）
        verify(mapper).markFailed(eq(1L), any(), eq(OutboxStatus.PENDING.name()), eq(1),
                contains("boom"), any(LocalDateTime.class));
        verify(mapper, never()).markDone(anyLong(), any(), any());
    }

    // ------------------------------------------------------------------
    // 4.9 round 6: 记账路径的版本闸 + 几处「不留痕就看不见」的问题。
    // ------------------------------------------------------------------

    /**
     * 用例 C —— 记账时传的必须是<b>认领时用的那个快照</b>。
     *
     * <p>SQL 里的「+1」是 SQL 的事, Java 侧不做算术 ⇒ 调用点不可能 off-by-one。
     */
    @Test
    void dispatch_passesClaimSnapshotVersion_toAccounting() {
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        // 快照版本不是 0 —— 用一个「不平凡」的值, 否则「传错成 +1 / -1」都测不出来
        // (42 与 round 5 那条 `dispatch_claimsWithVersionGuard` 用的 7 刻意不同,
        //  免得两条用例看起来像重复)
        row.setVersion(42);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(1L, 42)).thenReturn(1);
        when(mapper.markDone(anyLong(), any(), any(LocalDateTime.class))).thenReturn(1);

        dispatcher.dispatch();

        // 记账时传的必须是**认领时用的那个快照**（42）—— SQL 里的 "+1" 是 SQL 的事,
        // Java 侧不做算术 ⇒ 调用点不可能 off-by-one。
        verify(mapper).markDone(eq(1L), eq(42), any(LocalDateTime.class));
    }

    /**
     * 用例 D —— 候选查询<b>没读出 version</b> ⇒ 不能猜 0 去认领。
     *
     * <p>猜 0 ⇒ {@code AND version = 0} 永不匹配 ⇒ 该行每轮都被静默跳过、永不投递。
     */
    @Test
    void dispatch_skipsRow_whenVersionSnapshotMissing() {
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        row.setVersion(null);          // 候选查询没读出版本列
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));

        dispatcher.dispatch();

        // **不能**猜 0 去认领（猜 0 ⇒ 版本永不匹配 ⇒ 该行静默永不投递）
        verify(mapper, never()).claimForProcessing(anyLong(), any());
        // 跳过的一行**也不能**被记账（防「跳过前顺手记了一次失败」）
        verify(mapper, never()).markDone(anyLong(), any(), any());
        verify(mapper, never()).markFailed(anyLong(), any(), any(), anyInt(), any(), any());
        verify(publisher, never()).publishEvent(ArgumentMatchers.<Object>any());
    }

    /**
     * 用例 E —— 认领**已成功**但任务没能进队列（抛的不是 RejectedExecutionException）
     * ⇒ 必须在异常逸出前先结算（退回 PENDING, 不计一次失败）。
     */
    @Test
    void dispatch_releasesRow_whenSubmitThrowsUnexpectedRuntimeException() {
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(1L, 0)).thenReturn(1);
        // 不是 RejectedExecutionException ⇒ 走 round 6 新增的那一支。
        // ⚠ 不能用 Mockito 去 stub ThreadPoolTaskExecutor.submit():
        //    dispatcher 根本不调它 —— 它拿的是 getThreadPoolExecutor() 返回的
        //    java.util.concurrent.ThreadPoolExecutor, 直接调那个对象的 submit();
        //    而 ThreadPoolExecutor.submit(Runnable) 内部调的 execute(Runnable)
        //    是**可重写的** ⇒ 覆盖 execute() 就能让 submit 抛出我们想要的异常。
        ThreadPoolTaskExecutor brokenExecutor = mock(ThreadPoolTaskExecutor.class);
        when(brokenExecutor.getThreadPoolExecutor()).thenReturn(new ExplodingPool());
        OutboxDispatcher brokenDispatcher = new OutboxDispatcher(
                mapper, publisher, props, List.of(), brokenExecutor, new NoopTxManager());

        assertThatThrownBy(() -> brokenDispatcher.dispatch())
                .isInstanceOf(IllegalStateException.class);

        // 认领已成功 ⇒ 这一行必须在异常逸出前被结算（退回 PENDING, 不计一次失败）
        verify(mapper).markFailed(eq(1L), eq(0), eq(OutboxStatus.PENDING.name()), eq(0),
                contains("executor boom"), any(LocalDateTime.class));
    }

    /**
     * 用例 F —— 运行期把 {@code dispatch-timeout-ms} 配成 0 ⇒ 必须**明确报错**,
     * 而不是「一行也认领不到且没有任何告警」。
     */
    @Test
    void dispatch_rejectsNonPositiveDispatchTimeout() {
        props.setDispatchTimeoutMs(0);

        assertThatThrownBy(() -> dispatcher.dispatch())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("dispatch-timeout-ms");

        verify(mapper, never()).selectPendingBatch(anyInt(), any(LocalDateTime.class));
    }

    /**
     * 用例 G —— 构造期就配错 ⇒ fail-fast（构造器抛异常）。
     */
    @Test
    void constructor_rejectsNonPositiveDispatchTimeout() {
        props.setDispatchTimeoutMs(0);
        assertThatThrownBy(() -> new OutboxDispatcher(
                mapper, publisher, props, List.of(), executor, new NoopTxManager()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("dispatch-timeout-ms");
    }

    /**
     * 用例 H —— 截断<b>不能劈开代理对</b>。
     *
     * <p>⚠ 消息要<b>真的超过截断上限</b>（1000）才会走截断分支 —— 短消息根本不会被截,
     * 那样的用例等于什么都没验。
     * <p>构造: 让代理对的<b>高位</b>正好落在 UTF-16 下标 999 ⇒ 按 code unit 截
     * ({@code substring(0, 1000)}) 会把代理对劈成两个孤立代理 ⇒ 孤立代理在 JDBC 客户端
     * 编码成 UTF-8 时会被替换成 '?'（MySQL 收到的是**合法**的 '?', utf8mb4 列不报错,
     * strict 模式也不报错 —— strict 只在「列字符集装不下该字符」时才报）⇒ 也就是说,
     * 旧实现不会炸, 只是**悄悄把 emoji 写成了 '?'**; 按**码点**截则原样保留整个 emoji。
     * <p>a 的个数按异常前缀长度动态算 ⇒ 前缀变了也不会悄悄退化成「不截断」。
     */
    @Test
    void truncate_doesNotSplitSurrogatePairs() {
        String emoji = "😀";                       // 一个代理对（2 个 UTF-16 code unit）
        // ⚠ 前缀长度必须按「<b>带 message</b>」的 toString() 算 —— dispatcher 记的是
        // root.toString() = "类名: message" ⇒ 前缀含 ": "。
        // （用无参构造算会少 2 个字符 ⇒ emoji 的高位就落不到下标 999 ⇒ 用例退化。）
        int prefixLen = new IllegalStateException("x").toString().length() - 1;
        int aCount = 999 - prefixLen;               // 让 emoji 的高位落在下标 999
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < aCount; i++) {
            sb.append('a');
        }
        String message = sb.append(emoji).append('b').toString();

        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(1L, 0)).thenReturn(1);
        doThrow(new IllegalStateException(message))
                .when(publisher).publishEvent(ArgumentMatchers.<Object>any());

        dispatcher.dispatch();

        ArgumentCaptor<String> err = ArgumentCaptor.forClass(String.class);
        verify(mapper).markFailed(eq(1L), any(), any(), anyInt(), err.capture(), any(LocalDateTime.class));
        String captured = err.getValue();
        // 截断后那个 emoji 必须**完整**（代理对没被劈开）
        assertThat(captured).contains(emoji);
        // 并且整串里没有任何「孤立代理」
        assertThat(hasLoneSurrogate(captured)).isFalse();
    }

    /** 整串里是否存在没配对的代理字符（被劈开的 emoji 会留下这种痕迹）。 */
    private static boolean hasLoneSurrogate(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= s.length() || !Character.isLowSurrogate(s.charAt(i + 1))) {
                    return true;
                }
            } else if (Character.isLowSurrogate(c)) {
                if (i == 0 || !Character.isHighSurrogate(s.charAt(i - 1))) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 一个「接到任务就抛非 Rejected 异常」的<b>真</b> {@link java.util.concurrent.ThreadPoolExecutor} ——
     * {@code ThreadPoolExecutor.submit(Runnable)} 内部会调 {@code execute(Runnable)}
     * ⇒ 覆盖它就能让 {@code submit} 抛出我们想要的异常。
     */
    private static final class ExplodingPool extends java.util.concurrent.ThreadPoolExecutor {
        ExplodingPool() {
            super(1, 1, 0L, TimeUnit.MILLISECONDS, new java.util.concurrent.LinkedBlockingQueue<>());
        }

        @Override
        public void execute(Runnable command) {
            throw new IllegalStateException("executor boom");
        }
    }

    // ------------------------------------------------------------------
    // 4.9 round 8: RejectedExecutionException 分支的结算加固。
    //
    // 背景: 那条分支原来**裸调** releaseWithoutAttempt ⇒ 结算自己抛异常（DB 抖动）
    //   ⇒ 异常从 claimAndSubmit 逸出 ⇒ 冒到 dispatch0 ⇒ dispatch() 的 catch
    //   ⇒ **整批 dispatch 中止** ⇒ 那一轮剩下的候选行白跑一轮。
    //   现在那条分支自己包了一层 try/catch ⇒ 结算失败只记一条 ERROR,
    //   剩下的候选行继续被认领。
    // ------------------------------------------------------------------

    /**
     * 用例 I —— executor 拒收 + <b>结算自己失败</b> ⇒
     * ① {@code dispatch()} <b>不抛</b>异常（结算异常不能顶掉「executor 拒收」这个根因）;
     * ② <b>整批没有被中断</b> —— 第二行候选<b>仍然被认领</b>。
     *
     * <p>怎么造「executor 拒收」: {@code ThreadPoolTaskExecutor} 内部那个
     * {@link java.util.concurrent.ThreadPoolExecutor} 在 <b>shutdown 之后</b>再
     * {@code submit} 会抛 {@link java.util.concurrent.RejectedExecutionException}
     * ⇒ 这里直接 {@code executor.shutdown()}（不是 mock —— dispatcher 拿的是
     * {@code getThreadPoolExecutor()} 返回的真池, 它从不返回 null）。
     *
     * <p>怎么造「结算失败」: mock 的 {@code markFailed} 抛一个 {@link RuntimeException}
     * （{@code claimForProcessing} 仍要返回 1, 否则根本走不到 submit）。
     *
     * <p>⚠ 候选放<b>两行</b>且两行都认领成功 ⇒ 两行都会撞上拒收 ⇒ 两行都会走结算
     * ⇒ 结算对第 2 行也失败, 但那**不影响**本用例的两条断言。
     */
    @Test
    void dispatch_keepsProcessingTheBatch_whenSettlementFailsAfterExecutorRejection() {
        // executor 已关 ⇒ submit 抛 RejectedExecutionException
        executor.shutdown();
        props.setDispatchTimeoutMs(1000);
        EventOutbox row1 = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        EventOutbox row2 = pendingRow(2L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class)))
                .thenReturn(List.of(row1, row2));
        // 两行都认领成功 ⇒ 都会走到 submit ⇒ 都会撞上拒收
        when(mapper.claimForProcessing(anyLong(), any())).thenReturn(1);
        // 结算自己失败（DB 抖动）
        when(mapper.markFailed(anyLong(), any(), any(), anyInt(), any(), any()))
                .thenThrow(new RuntimeException("db down"));

        // ① 结算异常不能顶掉「executor 拒收」这个根因 ⇒ dispatch() 不抛
        assertThatCode(() -> dispatcher.dispatch()).doesNotThrowAnyException();

        // ② 整批没有被中断 ⇒ 第二行候选**仍然被认领**
        verify(mapper).claimForProcessing(eq(1L), any());
        verify(mapper).claimForProcessing(eq(2L), any());
    }

    // ------------------------------------------------------------------
    // 4.10: occurredAt 的往返。
    //
    // payload 是 Hutool 写的 ⇒ occurredAt 在里面是 epoch millis。
    // occurredAt **一直**带 @JsonIgnore（outbox 上线那次提交 98d8546 就有了,
    // 早于 4.9）⇒ Jackson 根本不读它 ⇒ listener 拿到的 occurredAt 是
    // 「派发时刻」而不是「真实发生时刻」⇒ SLA 计时起点漂移。
    //
    // ⚠ 但漂移是 **4.9 才显形**的 —— 4.9 之前**没有**这个漂移: 那时
    //   DefaultEventBus.publish 既直发、又写 outbox 行 ⇒ listener 被投递两次
    //   （直发那次 = 真实发生时刻, 经 dispatcher 那次 = 派发时刻）; 而 t_sla_event
    //   的 UNIQUE KEY (exception_id, event_type, current_level, deleted) 让
    //   **先落库的那行留下** ⇒ 直发那次赢 ⇒ **4.9 删掉直发**才是漂移的引入点。
    // ------------------------------------------------------------------

    /**
     * 存量 outbox 行（payload 里的 occurredAt 是 epoch millis）必须能被还原。
     *
     * <p>这是本轮最关键的一条：<b>存量行不能因为这次改动变成毒丸</b>。
     * 4.10 之前 Jackson 默认拒收裸时间戳 ⇒ 直接去掉 @JsonIgnore 会让
     * 每一行都抛 MismatchedInputException ⇒ 重试到 maxRetries 后进 DEAD_LETTER。
     */
    @Test
    void dispatch_restoresOccurredAt_fromEpochMillisPayload() {
        long epochMilli = 1795654673465L;
        String payload = "{\"eventId\":\"evt-1\",\"tenantId\":1,\"countryId\":1,"
                + "\"oldState\":\"DRAFT\",\"newState\":\"ACTIVE\",\"operatorId\":1,"
                + "\"occurredAt\":" + epochMilli + "}";
        EventOutbox row = pendingRow(1L, "country.state_changed", payload, 0, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(1L, 0)).thenReturn(1);
        when(mapper.markDone(anyLong(), any(), any(LocalDateTime.class))).thenReturn(1);

        dispatcher.dispatch();

        ArgumentCaptor<CountryStateChangedEvent> captor =
                ArgumentCaptor.forClass(CountryStateChangedEvent.class);
        verify(publisher).publishEvent(captor.capture());
        // ⚠ 必须按**毫秒**比较: 写侧是 LocalDateTime.now()（纳秒精度）,
        // 读侧是 epoch millis（毫秒精度）⇒ LocalDateTime.equals() 必然不等。
        assertThat(captor.getValue().getOccurredAt()
                        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
                .as("occurredAt 必须从 payload 的 epoch millis 还原 —— 而不是反序列化那一刻")
                .isEqualTo(epochMilli);
    }

    /**
     * ISO 串也要能读 —— 那是 Jackson 自己（WRITE_DATES_AS_TIMESTAMPS=false）
     * 写出来的格式。将来若有人把 payload 写侧换成 Jackson，这条路径不能炸。
     */
    @Test
    void dispatch_restoresOccurredAt_fromIsoPayload() {
        String payload = "{\"eventId\":\"evt-1\",\"tenantId\":1,\"countryId\":1,"
                + "\"oldState\":\"DRAFT\",\"newState\":\"ACTIVE\",\"operatorId\":1,"
                + "\"occurredAt\":\"2026-11-26T08:57:53.465\"}";
        EventOutbox row = pendingRow(1L, "country.state_changed", payload, 0, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(1L, 0)).thenReturn(1);
        when(mapper.markDone(anyLong(), any(), any(LocalDateTime.class))).thenReturn(1);

        dispatcher.dispatch();

        ArgumentCaptor<CountryStateChangedEvent> captor =
                ArgumentCaptor.forClass(CountryStateChangedEvent.class);
        verify(publisher).publishEvent(captor.capture());
        assertThat(captor.getValue().getOccurredAt())
                .as("ISO 串形式的 occurredAt 必须能还原")
                .isEqualTo(LocalDateTime.of(2026, 11, 26, 8, 57, 53, 465_000_000));
    }

    /**
     * payload 里没有 occurredAt 时**不得抛异常** —— 字段落到它自己的初始化值
     * （LocalDateTime.now()）即可。（现成的 COUNTRY_PAYLOAD 就是这个形状。）
     *
     * <p>⚠ 断言必须**守住那个初始化值**: 只验「不抛异常 + 标 DONE」的话,
     * 将来有人把 {@code occurredAt} 的默认值改掉（或者让 payload 缺字段时
     * 悄悄填成别的时刻）这条用例照样绿 ⇒ 补上窗口断言。
     */
    @Test
    void dispatch_acceptsPayloadWithoutOccurredAt() {
        LocalDateTime before = LocalDateTime.now();
        EventOutbox row = pendingRow(1L, "country.state_changed", COUNTRY_PAYLOAD, 0, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(1L, 0)).thenReturn(1);
        when(mapper.markDone(anyLong(), any(), any(LocalDateTime.class))).thenReturn(1);

        dispatcher.dispatch();
        LocalDateTime after = LocalDateTime.now();

        ArgumentCaptor<CountryStateChangedEvent> captor =
                ArgumentCaptor.forClass(CountryStateChangedEvent.class);
        verify(publisher).publishEvent(captor.capture());
        verify(mapper).markDone(eq(1L), any(), any(LocalDateTime.class));
        verify(mapper, never()).markFailed(anyLong(), any(), any(), anyInt(), any(), any());
        // payload 里没有 occurredAt ⇒ 字段落到**它自己的初始化值**
        // （= 反序列化那一刻, 不是「真实发生时刻」—— 那个值在这个 payload 里
        //   根本不存在）⇒ 必须落在 [dispatch 前, dispatch 后] 这个窗口里。
        assertThat(captor.getValue().getOccurredAt())
                .as("payload 没有 occurredAt 时, 字段必须落到自己的初始化值（反序列化那一刻）")
                .isBetween(before, after);
    }

    /**
     * payload 里的 occurredAt **不可解析**时，这一行必须被**记成失败**，
     * 而不是被静默地当成「发生了但时间未知」。
     *
     * <p>为什么锁这条：4.10 之前 @JsonIgnore 让这个字段根本不参与解析 ⇒
     * 任何 occurredAt 都能过。4.10 之后它参与解析 ⇒ 坏值会让整行失败。
     * 这是**有意的行为变化**，必须钉住 —— 否则将来有人「顺手」把它
     * 降级成「解析不了就用 now()」，SLA 计时就又漂回去了。
     */
    @Test
    void dispatch_recordsFailure_whenOccurredAtIsUnparseable() {
        String payload = "{\"eventId\":\"evt-1\",\"tenantId\":1,\"countryId\":1,"
                + "\"oldState\":\"DRAFT\",\"newState\":\"ACTIVE\",\"operatorId\":1,"
                + "\"occurredAt\":\"not-a-date\"}";
        EventOutbox row = pendingRow(1L, "country.state_changed", payload, 0, 3);
        when(mapper.selectPendingBatch(anyInt(), any(LocalDateTime.class))).thenReturn(List.of(row));
        when(mapper.claimForProcessing(1L, 0)).thenReturn(1);

        dispatcher.dispatch();

        verify(publisher, never()).publishEvent(ArgumentMatchers.<Object>any());
        // ⚠ 再钉一次 ApplicationEvent 那个重载: dispatcher 现在调的是
        //   publishEvent(Object)（event 的静态类型是 DomainEvent, 不是 ApplicationEvent）
        //   ⇒ 上面那条验的正是它; 但将来 dispatcher 若改用 publishEvent(ApplicationEvent),
        //   上面那条会**静默放过** ⇒ 这里补一条堵住那个口子。
        verify(publisher, never()).publishEvent(any(ApplicationEvent.class));
        verify(mapper).markFailed(eq(1L), any(), eq(OutboxStatus.PENDING.name()), eq(1),
                contains("not-a-date"), any(LocalDateTime.class));
        verify(mapper, never()).markDone(anyLong(), any(), any());
    }
}
