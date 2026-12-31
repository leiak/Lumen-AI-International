package com.lumen.notification.channel;

import com.lumen.notification.config.NotificationProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** 真实 SMTP 邮件渠道：lumen.notification.email.mode=smtp 时替代 Mock (4.57). */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "lumen.notification.email", name = "mode", havingValue = "smtp")
public class SmtpEmailProvider implements ChannelProvider {

    private final JavaMailSender mailSender;
    private final NotificationProperties props;

    @Override
    public String channel() {
        return "EMAIL";
    }

    @Override
    public SendResult send(SendRequest req) {
        try {
            SimpleMailMessage msg = new SimpleMailMessage();
            msg.setFrom(props.getEmail().getFrom());
            msg.setTo(req.receiver());
            msg.setSubject(req.subject() == null ? "" : req.subject());
            msg.setText(req.content() == null ? "" : req.content());
            mailSender.send(msg);
            return new SendResult(true, "smtp-" + UUID.randomUUID(), null);
        } catch (Exception ex) {
            String err = truncate(ex.getClass().getSimpleName() + ": " + ex.getMessage());
            log.warn("[SMTP-EMAIL] to={} failed: {}", req.receiver(), err);
            return new SendResult(false, null, err);
        }
    }

    private static String truncate(String s) {
        if (s == null) return null;
        return s.length() > 480 ? s.substring(0, 480) : s;
    }
}
