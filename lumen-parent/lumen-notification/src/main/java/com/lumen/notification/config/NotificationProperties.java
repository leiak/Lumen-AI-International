package com.lumen.notification.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** 通知配置（4.57）：渠道模式 / 默认语言 / 去重 / 限流 / 重试 / 内部接收邮箱. */
@Data
@Component
@ConfigurationProperties(prefix = "lumen.notification")
public class NotificationProperties {

    /** 默认模板语言. */
    private String defaultLocale = "zh-CN";

    /** 同事件去重窗口（小时）. */
    private int dedupWindowHours = 24;

    /** 每租户每渠道每日创建上限（0=不限）. */
    private int dailyLimit = 5000;

    /** 最大重试次数. */
    private int maxRetry = 3;

    /** 重试退避秒表（按 retry_count 取下标，越界取末项）. */
    private List<Long> backoffSeconds = new ArrayList<>(List.of(60L, 300L, 1800L));

    /** 内部接收邮箱（紧急事件，如异常升级）. */
    private List<String> internalEmails = new ArrayList<>();

    private Email email = new Email();
    private Sms sms = new Sms();
    private Im im = new Im();

    @Data
    public static class Email {
        /** mock | smtp. */
        private String mode = "mock";
        private String from = "no-reply@lumen.local";
        private String host = "localhost";
        private int port = 25;
        private String username;
        private String password;
        private boolean starttls = true;
        private long connectTimeoutMs = 5000;
        private long readTimeoutMs = 5000;
    }

    @Data
    public static class Sms {
        /** mock | http. */
        private String mode = "mock";
        private String url;
        private String token;
        private String sign = "LUMEN";
    }

    @Data
    public static class Im {
        /** mock | http. */
        private String mode = "mock";
        private String url;
        private String token;
    }
}
