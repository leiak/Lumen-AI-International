package com.lumen.notification.channel;

import com.lumen.notification.config.NotificationProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** HTTP 短信网关渠道：POST JSON 到 lumen.notification.sms.url (4.57). */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "lumen.notification.sms", name = "mode", havingValue = "http")
public class HttpSmsProvider implements ChannelProvider {

    private final ChannelHttpClient httpClient;
    private final NotificationProperties props;

    @Override
    public String channel() {
        return "SMS";
    }

    @Override
    public SendResult send(SendRequest req) {
        NotificationProperties.Sms cfg = props.getSms();
        if (cfg.getUrl() == null || cfg.getUrl().isBlank()) {
            return new SendResult(false, null, "sms gateway url not configured");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("to", req.receiver());
        body.put("content", req.content());
        body.put("templateCode", req.templateCode());
        body.put("sign", cfg.getSign());
        ChannelHttpClient.PostResult res = httpClient.postJson(cfg.getUrl(), cfg.getToken(), body);
        if (res.ok()) {
            return new SendResult(true, "sms-" + System.currentTimeMillis(), null);
        }
        String err = res.error() != null ? res.error() : "sms gateway http " + res.status();
        log.warn("[HTTP-SMS] to={} failed: {}", req.receiver(), err);
        return new SendResult(false, null, err);
    }
}
