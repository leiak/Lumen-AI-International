package com.lumen.notification.channel;

import com.lumen.notification.config.NotificationProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 4.57 真实渠道适配器（SMTP / HTTP SMS / HTTP IM）与 Mock 兼容单测. */
@ExtendWith(MockitoExtension.class)
class ChannelProviderTest {

    @Mock private JavaMailSender mailSender;
    @Mock private ChannelHttpClient httpClient;

    private NotificationProperties props() {
        return new NotificationProperties();
    }

    @Test
    @DisplayName("SmtpEmailProvider 成功：from/to/subject/text 正确，messageId 以 smtp- 开头")
    void smtp_success() {
        NotificationProperties p = props();
        p.getEmail().setFrom("ops@lumen.test");
        SmtpEmailProvider provider = new SmtpEmailProvider(mailSender, p);

        ChannelProvider.SendResult res = provider.send(new ChannelProvider.SendRequest(
                "ORDER_STATUS", "alice@example.com", "Subject X", "Body Y", Map.of("k", "v")));

        assertThat(res.ok()).isTrue();
        assertThat(res.messageId()).startsWith("smtp-");
        assertThat(res.error()).isNull();
        ArgumentCaptor<SimpleMailMessage> cap = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(cap.capture());
        SimpleMailMessage msg = cap.getValue();
        assertThat(msg.getFrom()).isEqualTo("ops@lumen.test");
        assertThat(msg.getTo()).containsExactly("alice@example.com");
        assertThat(msg.getSubject()).isEqualTo("Subject X");
        assertThat(msg.getText()).isEqualTo("Body Y");
    }

    @Test
    @DisplayName("SmtpEmailProvider 失败：异常转 SendResult(false, null, error) 不抛出")
    void smtp_failure() {
        NotificationProperties p = props();
        SmtpEmailProvider provider = new SmtpEmailProvider(mailSender, p);
        doThrow(new MailSendException("smtp 421 simulated")).when(mailSender).send(any(SimpleMailMessage.class));

        ChannelProvider.SendResult res = provider.send(new ChannelProvider.SendRequest(
                "WELCOME", "bob@example.com", "S", "C", null));

        assertThat(res.ok()).isFalse();
        assertThat(res.messageId()).isNull();
        assertThat(res.error()).contains("smtp 421");
    }

    @Test
    @DisplayName("HttpSmsProvider 成功：POST JSON 含 to/content/templateCode/sign，带 Bearer token")
    void httpSms_success() {
        NotificationProperties p = props();
        p.getSms().setMode("http");
        p.getSms().setUrl("https://sms.gateway.test/send");
        p.getSms().setToken("sms-token");
        p.getSms().setSign("LUMEN");
        when(httpClient.postJson(eq("https://sms.gateway.test/send"), eq("sms-token"), any()))
                .thenReturn(new ChannelHttpClient.PostResult(true, 200, "{\"ok\":true}", null));
        HttpSmsProvider provider = new HttpSmsProvider(httpClient, p);

        ChannelProvider.SendResult res = provider.send(new ChannelProvider.SendRequest(
                "EXCEPTION_ESCALATED", "13800001111", "S", "异常内容", null));

        assertThat(res.ok()).isTrue();
        assertThat(res.messageId()).startsWith("sms-");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> bodyCap = ArgumentCaptor.forClass(Map.class);
        verify(httpClient).postJson(eq("https://sms.gateway.test/send"), eq("sms-token"), bodyCap.capture());
        Map<String, Object> body = bodyCap.getValue();
        assertThat(body).containsEntry("to", "13800001111")
                .containsEntry("content", "异常内容")
                .containsEntry("templateCode", "EXCEPTION_ESCALATED")
                .containsEntry("sign", "LUMEN");
    }

    @Test
    @DisplayName("HttpSmsProvider 网关失败：返回 false + 错误信息；未配置 url 时不调用客户端")
    void httpSms_failureAndMissingUrl() {
        NotificationProperties p = props();
        p.getSms().setMode("http");
        p.getSms().setUrl("https://sms.gateway.test/send");
        when(httpClient.postJson(any(), any(), any()))
                .thenReturn(new ChannelHttpClient.PostResult(false, 500, null, "sms gateway http 500"));
        HttpSmsProvider provider = new HttpSmsProvider(httpClient, p);

        ChannelProvider.SendResult res = provider.send(new ChannelProvider.SendRequest(
                "EXCEPTION_ESCALATED", "13800001111", "S", "C", null));
        assertThat(res.ok()).isFalse();
        assertThat(res.error()).contains("500");

        NotificationProperties noUrl = props();
        noUrl.getSms().setMode("http");
        HttpSmsProvider provider2 = new HttpSmsProvider(httpClient, noUrl);
        ChannelProvider.SendResult res2 = provider2.send(new ChannelProvider.SendRequest(
                "T", "13800001111", "S", "C", null));
        assertThat(res2.ok()).isFalse();
        assertThat(res2.error()).contains("not configured");
        verify(httpClient).postJson(any(), any(), any());
        verifyNoInteractions(mailSender);
    }

    @Test
    @DisplayName("HttpImProvider 成功与失败语义一致")
    void httpIm_successAndFailure() {
        NotificationProperties p = props();
        p.getIm().setMode("http");
        p.getIm().setUrl("https://im.hook.test/notify");
        p.getIm().setToken("im-token");
        when(httpClient.postJson(eq("https://im.hook.test/notify"), eq("im-token"), any()))
                .thenReturn(new ChannelHttpClient.PostResult(true, 200, "ok", null));
        HttpImProvider provider = new HttpImProvider(httpClient, p);

        ChannelProvider.SendResult ok = provider.send(new ChannelProvider.SendRequest(
                "ORDER_STATUS", "user:9", "Subj", "Body", null));
        assertThat(ok.ok()).isTrue();
        assertThat(ok.messageId()).startsWith("im-");

        when(httpClient.postJson(any(), any(), any()))
                .thenReturn(new ChannelHttpClient.PostResult(false, 0, null, "ConnectException: timeout"));
        ChannelProvider.SendResult fail = provider.send(new ChannelProvider.SendRequest(
                "ORDER_STATUS", "user:9", "Subj", "Body", null));
        assertThat(fail.ok()).isFalse();
        assertThat(fail.error()).contains("timeout");
    }

    @Test
    @DisplayName("Mock 渠道保持恒成功（默认模式兼容既有 IT）")
    void mockProviders_stillOk() {
        ChannelProvider.SendRequest req = new ChannelProvider.SendRequest("WELCOME", "x@y.z", "s", "c", null);
        assertThat(new MockEmailProvider().send(req).ok()).isTrue();
        assertThat(new MockSmsProvider().send(req).ok()).isTrue();
        assertThat(new MockImProvider().send(req).ok()).isTrue();
        assertThat(new MockEmailProvider().channel()).isEqualTo("EMAIL");
        assertThat(new MockSmsProvider().channel()).isEqualTo("SMS");
        assertThat(new MockImProvider().channel()).isEqualTo("IM");
    }
}
