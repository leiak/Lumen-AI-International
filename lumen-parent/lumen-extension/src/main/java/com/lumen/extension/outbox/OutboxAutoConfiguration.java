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
 *
 * <p><b>⚠ 这里的 {@code @EnableScheduling} 是全应用的调度开关</b>: 主代码里
 * <b>只有本类这一处</b> {@code @EnableScheduling} ⇒ 任何模块的 {@code @Scheduled}
 * 方法都靠它才会被调度:
 * <ul>
 *   <li>{@code OutboxDispatcher}（本模块, outbox 轮询投递）;</li>
 *   <li>{@code OutboxStaleProcessingReaper}（本模块, 回收卡在 PROCESSING 的行）;</li>
 *   <li>{@code SlaEscalationScheduler}（lumen-cs, SLA 升级扫描）;</li>
 *   <li>{@code RateSyncService}（lumen-finance, 每日 00:30 汇率同步）。</li>
 * </ul>
 * ⇒ <b>把这个注解删掉 ⇒ 上面 4 个调度器全部静默停摆</b>（不只是 outbox）。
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
