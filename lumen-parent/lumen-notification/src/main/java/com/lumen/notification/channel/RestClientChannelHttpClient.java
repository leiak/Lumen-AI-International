package com.lumen.notification.channel;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

/** 基于 Spring RestClient 的渠道网关 HTTP 客户端 (4.57). */
@Slf4j
@Component
public class RestClientChannelHttpClient implements ChannelHttpClient {

    private final RestClient restClient = RestClient.create();

    @Override
    public PostResult postJson(String url, String bearerToken, Map<String, Object> body) {
        try {
            RestClient.RequestBodySpec spec = restClient.post().uri(url);
            if (bearerToken != null && !bearerToken.isBlank()) {
                spec = spec.header("Authorization", "Bearer " + bearerToken);
            }
            String resp = spec.body(body).retrieve().body(String.class);
            return new PostResult(true, 200, resp, null);
        } catch (Exception ex) {
            String err = ex.getClass().getSimpleName() + ": " + ex.getMessage();
            log.warn("Channel HTTP post failed: url={} error={}", url, err);
            return new PostResult(false, 0, null, truncate(err));
        }
    }

    private static String truncate(String s) {
        if (s == null) return null;
        return s.length() > 480 ? s.substring(0, 480) : s;
    }
}
