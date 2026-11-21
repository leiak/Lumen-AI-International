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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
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
}
