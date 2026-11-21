package com.lumen.extension.outbox.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
@EnableAsync
public class AsyncConfig {

    /**
     * outbox 消费线程池。
     *
     * <p><b>返回类型必须是 {@link ThreadPoolTaskExecutor} 而不是 {@code Executor}</b>
     * (4.9): {@code ThreadPoolTaskExecutor} 不是 {@code java.util.concurrent.ExecutorService}
     * (它实现的是 {@code AsyncListenableTaskExecutor}), 想拿到 {@code Future} 让
     * dispatcher 能 {@code get(timeout)} 等消费结果, 必须通过
     * {@code getThreadPoolExecutor().submit(...)} ⇒ 注入方需要具体类型。
     *
     * <p>{@code @Async("outboxExecutor")} 的解析只看它是不是 {@code Executor}
     * ⇒ 改成具体类型不影响 {@code @Async} 的按名查找。
     */
    @Bean("outboxExecutor")
    public ThreadPoolTaskExecutor outboxExecutor() {
        ThreadPoolTaskExecutor exec = new ThreadPoolTaskExecutor();
        exec.setCorePoolSize(2);
        exec.setMaxPoolSize(8);
        exec.setQueueCapacity(200);
        exec.setThreadNamePrefix("outbox-");
        exec.initialize();
        return exec;
    }
}
