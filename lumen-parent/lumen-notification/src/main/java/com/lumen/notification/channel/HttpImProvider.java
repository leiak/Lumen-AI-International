package com.lumen.notification.channel;

import com.lumen.notification.config.NotificationProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** HTTP IM webhook 渠道：POST JSON 到 lumen.notification.im.url (4.57). */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "lumen.notification.im", name = "mode", havingValue = "http")
public class HttpImProvider implements ChannelProvider {

    private final ChannelHttpClient httpClient;
    private final NotificationProperties props;

    @Override
    public String channel() {
        return "IM";
    }

    @Override
    public SendResult send(SendRequest req) {
        NotificationProperties.Im cfg = props.getIm();
        if (cfg.getUrl() == null || cfg.getUrl().isBlank()) {
            return new SendResult(false, null, "im webhook url not configured");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("receiver", req.receiver());
        body.put("subject", req.subject());
        body.put("content", req.content());
        body.put("templateCode", req.templateCode());
        ChannelHttpClient.PostResult res = httpClient.postJson(cfg.getUrl(), cfg.getToken(), body);
        if (res.ok()) {
            return new SendResult(true, "im-" + System.currentTimeMillis(), null);
        }
        String err = res.error() != null ? res.error() : "im webhook http " + res.status();
        log.warn("[HTTP-IM] to={} failed: {}", req.receiver(), err);
        return new SendResult(false, null, err);
    }
}
