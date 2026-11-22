package com.lumen.extension.outbox;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * outbox 模块的自动配置。
 *
 * <p>4.9: {@code defaultEventBus} 不再需要 {@code ApplicationEventPublisher}
 * —— {@link DefaultEventBus} 只写表, 投递由 {@link OutboxDispatcher} 负责。
 */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(OutboxProperties.class)
public class OutboxAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(EventBus.class)
    public EventBus defaultEventBus(EventOutboxMapper mapper) {
        return new DefaultEventBus(mapper);
    }
}
