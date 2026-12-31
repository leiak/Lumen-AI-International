package com.lumen.notification.channel;

import java.util.Map;

/** HTTP 渠道网关客户端（可 mock，4.57）. */
public interface ChannelHttpClient {

    PostResult postJson(String url, String bearerToken, Map<String, Object> body);

    record PostResult(boolean ok, int status, String body, String error) {}
}
