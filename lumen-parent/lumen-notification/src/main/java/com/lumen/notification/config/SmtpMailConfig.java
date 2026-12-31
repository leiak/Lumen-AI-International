package com.lumen.notification.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.util.Properties;

/** 仅在 email.mode=smtp 时创建 JavaMailSender（默认 mock 不连 SMTP） (4.57). */
@Configuration
public class SmtpMailConfig {

    @Bean
    @ConditionalOnProperty(prefix = "lumen.notification.email", name = "mode", havingValue = "smtp")
    public JavaMailSender javaMailSender(NotificationProperties props) {
        NotificationProperties.Email e = props.getEmail();
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(e.getHost());
        sender.setPort(e.getPort());
        boolean auth = e.getUsername() != null && !e.getUsername().isBlank();
        if (auth) {
            sender.setUsername(e.getUsername());
            sender.setPassword(e.getPassword());
        }
        sender.setDefaultEncoding("UTF-8");
        Properties p = sender.getJavaMailProperties();
        p.put("mail.transport.protocol", "smtp");
        p.put("mail.smtp.auth", String.valueOf(auth));
        p.put("mail.smtp.starttls.enable", String.valueOf(e.isStarttls()));
        p.put("mail.smtp.connectiontimeout", String.valueOf(e.getConnectTimeoutMs()));
        p.put("mail.smtp.timeout", String.valueOf(e.getReadTimeoutMs()));
        p.put("mail.smtp.writetimeout", String.valueOf(e.getReadTimeoutMs()));
        return sender;
    }
}
