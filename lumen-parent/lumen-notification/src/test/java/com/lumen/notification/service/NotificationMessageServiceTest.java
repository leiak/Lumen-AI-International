package com.lumen.notification.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lumen.common.api.PageResult;
import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.EventBus;
import com.lumen.notification.channel.ChannelProvider;
import com.lumen.notification.config.NotificationProperties;
import com.lumen.notification.dto.NotificationDtos;
import com.lumen.notification.entity.NotificationMessage;
import com.lumen.notification.entity.NotificationSendLog;
import com.lumen.notification.entity.NotificationTemplate;
import com.lumen.notification.error.NotificationErrorCode;
import com.lumen.notification.error.NotificationException;
import com.lumen.notification.event.NotificationEvent;
import com.lumen.notification.mapper.NotificationMessageMapper;
import com.lumen.notification.mapper.NotificationSendLogMapper;
import com.lumen.notification.mapper.NotificationTemplateMapper;
import com.lumen.notification.mapper.NotificationUnsubscribeMapper;
import com.lumen.notification.service.impl.NotificationMessageServiceImpl;
import com.lumen.numbering.service.NumberGenerator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 4.57 通知消息管道单测：trigger / 模板 / 退订 / 去重 / 限流 / 重试 / 死信 / 手工重试 / 到期扫描. */
@ExtendWith(MockitoExtension.class)
class NotificationMessageServiceTest {

    @Mock private ChannelProvider emailProvider;
    @Mock private NotificationTemplateMapper templateMapper;
    @Mock private NotificationMessageMapper messageMapper;
    @Mock private NotificationSendLogMapper sendLogMapper;
    @Mock private NotificationUnsubscribeMapper unsubscribeMapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private EventBus eventBus;

    private NotificationProperties props;
    private NotificationMessageServiceImpl svc;

    @BeforeEach
    void setUp() {
        props = new NotificationProperties();
        lenient().when(emailProvider.channel()).thenReturn("EMAIL");
        svc = new NotificationMessageServiceImpl(List.of(emailProvider), templateMapper, messageMapper,
                sendLogMapper, unsubscribeMapper, numberGenerator, eventBus, props);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    // ------------------------------------------------------------------ helpers

    private NotificationTemplate tpl(long id, String code, String channel, String locale, String subject, String content) {
        NotificationTemplate t = new NotificationTemplate();
        t.setId(id);
        t.setTenantId(7L);
        t.setCode(code);
        t.setChannel(channel);
        t.setLocale(locale);
        t.setSubject(subject);
        t.setContent(content);
        t.setStatus(1);
        return t;
    }

    private void stubTemplates(NotificationTemplate... rows) {
        when(templateMapper.selectList(any())).thenReturn(List.of(rows));
    }

    private void stubInsertAssignId(long id) {
        when(messageMapper.insert(any(NotificationMessage.class))).thenAnswer(inv -> {
            NotificationMessage m = inv.getArgument(0);
            m.setId(id);
            return 1;
        });
        lenient().when(numberGenerator.generate("NOTIFICATION_MESSAGE")).thenReturn("NTF20261231-0001");
    }

    private void stubNotUnsubscribedNotDuplicateNotLimited() {
        when(unsubscribeMapper.selectCount(any())).thenReturn(0L);
        when(messageMapper.selectCount(any())).thenReturn(0L);
    }

    private Map<String, Object> orderVars() {
        return Map.of("orderNo", "O-1001", "fromState", "PENDING_CONFIRM", "toState", "CONFIRMED", "action", "confirm");
    }

    private NotificationMessage message(long id, String status, String channel) {
        NotificationMessage m = new NotificationMessage();
        m.setId(id);
        m.setTenantId(7L);
        m.setMessageNo("NTF20261231-0001");
        m.setTemplateCode("ORDER_STATUS");
        m.setChannel(channel);
        m.setLocale("zh-CN");
        m.setReceiverAddr("alice@example.com");
        m.setReceiverUserId(601L);
        m.setSubject("S");
        m.setContent("C");
        m.setStatus(status);
        m.setRetryCount(0);
        m.setMaxRetry(3);
        m.setPayloadJson("{\"orderNo\":\"O-1001\"}");
        return m;
    }

    // ------------------------------------------------------------------ trigger

    @Test
    @DisplayName("trigger EMAIL 成功：模板渲染、状态 SENT、写 send_log、发 sent 事件")
    void trigger_emailSuccess() {
        stubTemplates(tpl(1L, "ORDER_STATUS", "EMAIL", "zh-CN",
                "委托单 ${orderNo} 状态更新：${toState}",
                "您的委托单 ${orderNo} 状态已由 ${fromState} 变更为 ${toState}（操作：${action}）。"));
        stubNotUnsubscribedNotDuplicateNotLimited();
        stubInsertAssignId(9501L);
        when(emailProvider.send(any())).thenReturn(new ChannelProvider.SendResult(true, "m-1", null));

        int created = svc.trigger(7L, "ORDER_STATUS", "order.state.changed", "ORDER", 801L,
                List.of(new NotificationRecipient("EMAIL", 601L, 501L, "alice@example.com")),
                orderVars(), "evt-1");

        assertThat(created).isEqualTo(1);
        ArgumentCaptor<NotificationMessage> cap = ArgumentCaptor.forClass(NotificationMessage.class);
        verify(messageMapper).insert(cap.capture());
        NotificationMessage m = cap.getValue();
        assertThat(m.getTenantId()).isEqualTo(7L);
        assertThat(m.getMessageNo()).isEqualTo("NTF20261231-0001");
        assertThat(m.getChannel()).isEqualTo("EMAIL");
        assertThat(m.getLocale()).isEqualTo("zh-CN");
        assertThat(m.getReceiverUserId()).isEqualTo(601L);
        assertThat(m.getReceiverCustomerId()).isEqualTo(501L);
        assertThat(m.getReceiverAddr()).isEqualTo("alice@example.com");
        assertThat(m.getBizType()).isEqualTo("ORDER");
        assertThat(m.getBizId()).isEqualTo(801L);
        assertThat(m.getEventKey()).isEqualTo("order.state.changed");
        assertThat(m.getSubject()).isEqualTo("委托单 O-1001 状态更新：CONFIRMED");
        assertThat(m.getContent()).isEqualTo("您的委托单 O-1001 状态已由 PENDING_CONFIRM 变更为 CONFIRMED（操作：confirm）。");
        assertThat(m.getDedupKey()).isEqualTo("7:evt-1:ORDER_STATUS:EMAIL:alice@example.com");
        assertThat(m.getStatus()).isEqualTo("SENT");
        assertThat(m.getSentAt()).isNotNull();
        assertThat(m.getRetryCount()).isZero();
        assertThat(m.getMaxRetry()).isEqualTo(3);
        assertThat(m.getPayloadJson()).contains("O-1001");

        ArgumentCaptor<NotificationSendLog> logCap = ArgumentCaptor.forClass(NotificationSendLog.class);
        verify(sendLogMapper).insert(logCap.capture());
        assertThat(logCap.getValue().getStatus()).isEqualTo(1);
        verify(eventBus).publish(any(NotificationEvent.Sent.class));
        verify(emailProvider).send(any());
    }

    @Test
    @DisplayName("trigger IN_APP 成功：不调外部 provider，仍写 send_log 并发 sent 事件")
    void trigger_inAppSuccess() {
        stubTemplates(tpl(4L, "ORDER_STATUS", "IN_APP", "zh-CN",
                "主题 ${orderNo}", "内容 ${orderNo}"));
        when(messageMapper.selectCount(any())).thenReturn(0L);
        stubInsertAssignId(9502L);

        int created = svc.trigger(7L, "ORDER_STATUS", "order.state.changed", "ORDER", 801L,
                List.of(new NotificationRecipient("IN_APP", 601L, 501L, "user:601")),
                orderVars(), "evt-2");

        assertThat(created).isEqualTo(1);
        verify(emailProvider, never()).send(any());
        ArgumentCaptor<NotificationMessage> cap = ArgumentCaptor.forClass(NotificationMessage.class);
        verify(messageMapper).insert(cap.capture());
        assertThat(cap.getValue().getChannel()).isEqualTo("IN_APP");
        assertThat(cap.getValue().getStatus()).isEqualTo("SENT");
        assertThat(cap.getValue().getReceiverAddr()).isEqualTo("user:601");
        verify(eventBus).publish(any(NotificationEvent.Sent.class));
    }

    @Test
    @DisplayName("trigger 模板缺失抛 TEMPLATE_NOT_FOUND(13001)")
    void trigger_missingTemplate() {
        when(templateMapper.selectList(any())).thenReturn(List.of());
        assertThatThrownBy(() -> svc.trigger(7L, "ORDER_STATUS", "order.state.changed", "ORDER", 801L,
                List.of(new NotificationRecipient("EMAIL", 601L, 501L, "alice@example.com")),
                orderVars(), "evt-1"))
                .isInstanceOf(NotificationException.class)
                .satisfies(ex -> assertThat(((NotificationException) ex).getErrorCode())
                        .isEqualTo(NotificationErrorCode.TEMPLATE_NOT_FOUND));
        verify(messageMapper, never()).insert(any(NotificationMessage.class));
    }

    @Test
    @DisplayName("trigger 不支持渠道抛 CHANNEL_UNSUPPORTED(13006)")
    void trigger_unsupportedChannel() {
        assertThatThrownBy(() -> svc.trigger(7L, "ORDER_STATUS", "order.state.changed", "ORDER", 801L,
                List.of(new NotificationRecipient("FAX", 601L, 501L, "12345")),
                orderVars(), "evt-1"))
                .isInstanceOf(NotificationException.class)
                .satisfies(ex -> assertThat(((NotificationException) ex).getErrorCode())
                        .isEqualTo(NotificationErrorCode.CHANNEL_UNSUPPORTED));
        verify(messageMapper, never()).insert(any(NotificationMessage.class));
    }

    @Test
    @DisplayName("trigger 已退订 EMAIL 跳过（不建消息不发事件）")
    void trigger_unsubscribedSkipped() {
        stubTemplates(tpl(1L, "ORDER_STATUS", "EMAIL", "zh-CN", "S ${orderNo}", "C ${orderNo}"));
        when(unsubscribeMapper.selectCount(any())).thenReturn(1L);

        int created = svc.trigger(7L, "ORDER_STATUS", "order.state.changed", "ORDER", 801L,
                List.of(new NotificationRecipient("EMAIL", 601L, 501L, "alice@example.com")),
                orderVars(), "evt-1");

        assertThat(created).isZero();
        verify(messageMapper, never()).insert(any(NotificationMessage.class));
        verify(sendLogMapper, never()).insert(any(NotificationSendLog.class));
        verify(eventBus, never()).publish(any());
        verify(emailProvider, never()).send(any());
    }

    @Test
    @DisplayName("trigger 同 eventId 去重窗口内命中跳过")
    void trigger_duplicateSkipped() {
        stubTemplates(tpl(1L, "ORDER_STATUS", "EMAIL", "zh-CN", "S ${orderNo}", "C ${orderNo}"));
        when(unsubscribeMapper.selectCount(any())).thenReturn(0L);
        when(messageMapper.selectCount(any())).thenReturn(1L);

        int created = svc.trigger(7L, "ORDER_STATUS", "order.state.changed", "ORDER", 801L,
                List.of(new NotificationRecipient("EMAIL", 601L, 501L, "alice@example.com")),
                orderVars(), "evt-1");

        assertThat(created).isZero();
        verify(messageMapper, never()).insert(any(NotificationMessage.class));
        verify(emailProvider, never()).send(any());
    }

    @Test
    @DisplayName("trigger 无 dedupBase 不做去重；每日上限命中则跳过")
    void trigger_dailyLimitSkipped() {
        props.setDailyLimit(1);
        stubTemplates(tpl(1L, "ORDER_STATUS", "EMAIL", "zh-CN", "S ${orderNo}", "C ${orderNo}"));
        when(unsubscribeMapper.selectCount(any())).thenReturn(0L);
        when(messageMapper.selectCount(any())).thenReturn(1L);

        int created = svc.trigger(7L, "ORDER_STATUS", "order.state.changed", "ORDER", 801L,
                List.of(new NotificationRecipient("EMAIL", 601L, 501L, "alice@example.com")),
                orderVars(), null);

        assertThat(created).isZero();
        verify(messageMapper, never()).insert(any(NotificationMessage.class));
        verify(emailProvider, never()).send(any());
    }

    @Test
    @DisplayName("trigger 渠道失败 → RETRYING（retry_count=1、next_retry_at≈now+60s、last_error、send_log status=0、发 failed 事件）")
    void trigger_providerFailureGoesRetrying() {
        stubTemplates(tpl(1L, "ORDER_STATUS", "EMAIL", "zh-CN", "S ${orderNo}", "C ${orderNo}"));
        stubNotUnsubscribedNotDuplicateNotLimited();
        stubInsertAssignId(9503L);
        when(emailProvider.send(any())).thenReturn(new ChannelProvider.SendResult(false, null, "smtp 421 simulated"));
        LocalDateTime before = LocalDateTime.now();

        int created = svc.trigger(7L, "ORDER_STATUS", "order.state.changed", "ORDER", 801L,
                List.of(new NotificationRecipient("EMAIL", 601L, 501L, "alice@example.com")),
                orderVars(), "evt-3");

        assertThat(created).isEqualTo(1);
        ArgumentCaptor<NotificationMessage> cap = ArgumentCaptor.forClass(NotificationMessage.class);
        verify(messageMapper, times(2)).updateById(cap.capture());
        // updates: SENDING -> (fail) RETRYING
        NotificationMessage last = cap.getValue();
        assertThat(last.getStatus()).isEqualTo("RETRYING");
        assertThat(last.getRetryCount()).isEqualTo(1);
        assertThat(last.getLastError()).contains("smtp 421");
        assertThat(last.getNextRetryAt()).isAfter(before.plusSeconds(55)).isBefore(LocalDateTime.now().plusSeconds(70));

        ArgumentCaptor<NotificationSendLog> logCap = ArgumentCaptor.forClass(NotificationSendLog.class);
        verify(sendLogMapper).insert(logCap.capture());
        assertThat(logCap.getValue().getStatus()).isEqualTo(0);
        assertThat(logCap.getValue().getErrorMsg()).contains("smtp 421");

        ArgumentCaptor<NotificationEvent> evtCap = ArgumentCaptor.forClass(NotificationEvent.class);
        verify(eventBus).publish(evtCap.capture());
        assertThat(evtCap.getValue()).isInstanceOf(NotificationEvent.Failed.class);
        NotificationEvent.Failed failed = (NotificationEvent.Failed) evtCap.getValue();
        assertThat(failed.getRetryCount()).isEqualTo(1);
        assertThat(failed.getError()).contains("smtp 421");
    }

    @Test
    @DisplayName("trigger 首次失败即达 maxRetry（=1）→ DEAD，发 dead 事件")
    void trigger_providerFailureExhaustedGoesDead() {
        props.setMaxRetry(1);
        stubTemplates(tpl(1L, "ORDER_STATUS", "EMAIL", "zh-CN", "S ${orderNo}", "C ${orderNo}"));
        stubNotUnsubscribedNotDuplicateNotLimited();
        stubInsertAssignId(9504L);
        when(emailProvider.send(any())).thenReturn(new ChannelProvider.SendResult(false, null, "smtp 421 simulated"));

        svc.trigger(7L, "ORDER_STATUS", "order.state.changed", "ORDER", 801L,
                List.of(new NotificationRecipient("EMAIL", 601L, 501L, "alice@example.com")),
                orderVars(), "evt-4");

        ArgumentCaptor<NotificationMessage> cap = ArgumentCaptor.forClass(NotificationMessage.class);
        verify(messageMapper, times(2)).updateById(cap.capture());
        NotificationMessage last = cap.getValue();
        assertThat(last.getStatus()).isEqualTo("DEAD");
        assertThat(last.getRetryCount()).isEqualTo(1);
        assertThat(last.getNextRetryAt()).isNull();
        verify(eventBus).publish(any(NotificationEvent.Dead.class));
    }

    @Test
    @DisplayName("trigger 渠道无 provider → 失败进入重试且 last_error 说明未配置")
    void trigger_missingProviderFails() {
        NotificationMessageServiceImpl noProvider = new NotificationMessageServiceImpl(List.of(), templateMapper,
                messageMapper, sendLogMapper, unsubscribeMapper, numberGenerator, eventBus, props);
        stubTemplates(tpl(1L, "ORDER_STATUS", "EMAIL", "zh-CN", "S ${orderNo}", "C ${orderNo}"));
        stubNotUnsubscribedNotDuplicateNotLimited();
        stubInsertAssignId(9505L);

        int created = noProvider.trigger(7L, "ORDER_STATUS", "order.state.changed", "ORDER", 801L,
                List.of(new NotificationRecipient("EMAIL", 601L, 501L, "alice@example.com")),
                orderVars(), "evt-5");

        assertThat(created).isEqualTo(1);
        ArgumentCaptor<NotificationMessage> cap = ArgumentCaptor.forClass(NotificationMessage.class);
        verify(messageMapper, times(2)).updateById(cap.capture());
        assertThat(cap.getValue().getStatus()).isEqualTo("RETRYING");
        assertThat(cap.getValue().getLastError()).contains("渠道提供者未配置");
    }

    // ------------------------------------------------------------------ retry / detail / page

    @Test
    @DisplayName("管理端 retry：DEAD 消息重发成功 → SENT、retry_count 归零、发 sent 事件")
    void retry_deadResendSuccess() {
        NotificationMessage dead = message(9501L, "DEAD", "EMAIL");
        dead.setRetryCount(3);
        dead.setLastError("old error");
        when(messageMapper.selectById(9501L)).thenReturn(dead);
        when(emailProvider.send(any())).thenReturn(new ChannelProvider.SendResult(true, "m-2", null));

        NotificationDtos.MessageVO vo = svc.retry(9501L);

        assertThat(vo.getStatus()).isEqualTo("SENT");
        assertThat(vo.getRetryCount()).isZero();
        assertThat(vo.getLastError()).isNull();
        assertThat(vo.getSentAt()).isNotNull();
        assertThat(vo.getSubject()).isEqualTo("S");
        assertThat(vo.getContent()).isEqualTo("C");
        verify(eventBus).publish(any(NotificationEvent.Sent.class));
        verify(messageMapper, times(2)).updateById(any(NotificationMessage.class));
    }

    @Test
    @DisplayName("管理端 retry：非 RETRYING/DEAD 抛 MESSAGE_STATE_INVALID(13004)，不存在抛 13003")
    void retry_stateInvalidAndNotFound() {
        when(messageMapper.selectById(9501L)).thenReturn(message(9501L, "SENT", "EMAIL"));
        assertThatThrownBy(() -> svc.retry(9501L))
                .isInstanceOf(NotificationException.class)
                .satisfies(ex -> assertThat(((NotificationException) ex).getErrorCode())
                        .isEqualTo(NotificationErrorCode.MESSAGE_STATE_INVALID));
        verify(emailProvider, never()).send(any());

        when(messageMapper.selectById(9999L)).thenReturn(null);
        assertThatThrownBy(() -> svc.retry(9999L))
                .isInstanceOf(NotificationException.class)
                .satisfies(ex -> assertThat(((NotificationException) ex).getErrorCode())
                        .isEqualTo(NotificationErrorCode.MESSAGE_NOT_FOUND));
    }

    @Test
    @DisplayName("getDetail 映射 VO；不存在抛 MESSAGE_NOT_FOUND(13003)")
    void detail_and_missing() {
        NotificationMessage m = message(9501L, "SENT", "EMAIL");
        m.setId(9501L);
        m.setReadAt(null);
        LocalDateTime now = LocalDateTime.now();
        m.setCreatedAt(now);
        when(messageMapper.selectById(9501L)).thenReturn(m);

        NotificationDtos.MessageVO vo = svc.getDetail(9501L);
        assertThat(vo.getId()).isEqualTo(9501L);
        assertThat(vo.getMessageNo()).isEqualTo("NTF20261231-0001");
        assertThat(vo.getStatus()).isEqualTo("SENT");
        assertThat(vo.getReceiverAddr()).isEqualTo("alice@example.com");
        assertThat(vo.getCreatedAt()).isEqualTo(now);

        assertThatThrownBy(() -> svc.getDetail(404L))
                .isInstanceOf(NotificationException.class)
                .satisfies(ex -> assertThat(((NotificationException) ex).getErrorCode())
                        .isEqualTo(NotificationErrorCode.MESSAGE_NOT_FOUND));
    }

    @Test
    @DisplayName("page 分页映射头部字段")
    void page_mapsRecordsAndTotal() {
        NotificationMessage m = message(9501L, "SENT", "EMAIL");
        Page<NotificationMessage> page = new Page<>(1, 20);
        page.setRecords(List.of(m));
        page.setTotal(1);
        when(messageMapper.selectPage(any(Page.class), any())).thenReturn(page);

        PageResult<NotificationDtos.MessageVO> res = svc.page(1, 20, "sent", "email", "ORDER_STATUS", "alice");

        assertThat(res.getTotal()).isEqualTo(1);
        assertThat(res.getRecords()).hasSize(1);
        assertThat(res.getRecords().get(0).getId()).isEqualTo(9501L);
        assertThat(res.getRecords().get(0).getStatus()).isEqualTo("SENT");
        verify(messageMapper).selectPage(any(Page.class), any(Wrapper.class));
    }

    // ------------------------------------------------------------------ retryDue

    @Test
    @DisplayName("retryDue：到期 RETRYING 重发成功 → SENT 并恢复 TenantContext")
    void retryDue_resendsDueRow() {
        NotificationMessage due = message(9506L, "RETRYING", "EMAIL");
        due.setTenantId(7L);
        due.setRetryCount(1);
        NotificationMessage fresh = message(9506L, "RETRYING", "EMAIL");
        fresh.setTenantId(7L);
        fresh.setRetryCount(1);
        when(messageMapper.selectDueRetrying(any(LocalDateTime.class), anyInt())).thenReturn(List.of(due));
        when(messageMapper.selectById(9506L)).thenReturn(fresh);
        when(emailProvider.send(any())).thenReturn(new ChannelProvider.SendResult(true, "m-3", null));

        TenantContext.set(99L);
        int n = svc.retryDue();

        assertThat(n).isEqualTo(1);
        assertThat(fresh.getStatus()).isEqualTo("SENT");
        assertThat(TenantContext.get()).isEqualTo(99L);
        verify(eventBus).publish(any(NotificationEvent.Sent.class));
    }

    @Test
    @DisplayName("retryDue：无到期行返回 0；租户上下文为 null 时调用后保持 null")
    void retryDue_emptyAndContextCleared() {
        when(messageMapper.selectDueRetrying(any(LocalDateTime.class), anyInt())).thenReturn(List.of());

        int n = svc.retryDue();

        assertThat(n).isZero();
        assertThat(TenantContext.get()).isNull();
        verify(messageMapper, never()).selectById(any());
    }

    @Test
    @DisplayName("retryDue 单行异常隔离：不中断后续行")
    void retryDue_singleRowFailureIsolated() {
        NotificationMessage bad = message(9601L, "RETRYING", "EMAIL");
        bad.setTenantId(7L);
        NotificationMessage good = message(9602L, "RETRYING", "EMAIL");
        good.setTenantId(8L);
        NotificationMessage freshBad = message(9601L, "RETRYING", "EMAIL");
        freshBad.setTenantId(7L);
        NotificationMessage freshGood = message(9602L, "RETRYING", "EMAIL");
        freshGood.setTenantId(8L);
        when(messageMapper.selectDueRetrying(any(LocalDateTime.class), anyInt())).thenReturn(List.of(bad, good));
        when(messageMapper.selectById(9601L)).thenThrow(new RuntimeException("db glitch"));
        when(messageMapper.selectById(9602L)).thenReturn(freshGood);
        when(emailProvider.send(any())).thenReturn(new ChannelProvider.SendResult(true, "m-4", null));

        int n = svc.retryDue();

        assertThat(n).isEqualTo(1);
        assertThat(freshGood.getStatus()).isEqualTo("SENT");
        assertThat(TenantContext.get()).isNull();
        verify(numberGenerator, never()).generate(eq("OTHER"));
    }
}
