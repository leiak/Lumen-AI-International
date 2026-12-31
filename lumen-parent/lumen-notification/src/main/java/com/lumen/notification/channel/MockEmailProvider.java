package com.lumen.notification.channel;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@ConditionalOnProperty(prefix = "lumen.notification.email", name = "mode", havingValue = "mock", matchIfMissing = true)
public class MockEmailProvider implements ChannelProvider {

    @Override
    public String channel() {
        return "EMAIL";
    }

    @Override
    public SendResult send(SendRequest req) {
        log.info("[MOCK-EMAIL] to={} subject={} content={}", req.receiver(), req.subject(), req.content());
        return new SendResult(true, "mock-email-" + System.currentTimeMillis(), null);
    }
}
