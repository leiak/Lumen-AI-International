package com.lumen.notification.channel;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@ConditionalOnProperty(prefix = "lumen.notification.sms", name = "mode", havingValue = "mock", matchIfMissing = true)
public class MockSmsProvider implements ChannelProvider {

    @Override
    public String channel() {
        return "SMS";
    }

    @Override
    public SendResult send(SendRequest req) {
        log.info("[MOCK-SMS] to={} content={}", req.receiver(), req.content());
        return new SendResult(true, "mock-sms-" + System.currentTimeMillis(), null);
    }
}
