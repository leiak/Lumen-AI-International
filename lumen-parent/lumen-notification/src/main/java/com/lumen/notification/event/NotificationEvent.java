package com.lumen.notification.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.lumen.extension.outbox.DomainEvent;
import lombok.Getter;

/**
 * 通知消息事件家族（4.57）：一键一类、逐键注册，避免 outbox 毒丸.
 *
 * <p>4 个事件键：{@code notification.message.sent} / {@code notification.message.failed} /
 * {@code notification.message.dead} / {@code notification.message.read}.
 */
@Getter
public abstract class NotificationEvent extends DomainEvent {

    public static final String SENT = "notification.message.sent";
    public static final String FAILED = "notification.message.failed";
    public static final String DEAD = "notification.message.dead";
    public static final String READ = "notification.message.read";

    public static final String AT_MESSAGE = "NOTIFICATION_MESSAGE";

    private final Long tenantId;
    private final String aggregateType;

    protected NotificationEvent(Long tenantId, String aggregateType) {
        this.tenantId = tenantId;
        this.aggregateType = aggregateType == null ? AT_MESSAGE : aggregateType;
    }

    @Override
    public String aggregateType() {
        return aggregateType;
    }

    @Override
    public Long tenantId() {
        return tenantId;
    }

    public static Sent sent(Long tenantId, Long messageId, String channel, String templateCode,
                            String receiverAddr, Long receiverUserId) {
        return new Sent(tenantId, messageId, channel, templateCode, receiverAddr, receiverUserId, AT_MESSAGE);
    }

    public static Failed failed(Long tenantId, Long messageId, String channel, String templateCode,
                                String receiverAddr, Long receiverUserId, Integer retryCount, String error) {
        return new Failed(tenantId, messageId, channel, templateCode, receiverAddr, receiverUserId,
                retryCount, error, AT_MESSAGE);
    }

    public static Dead dead(Long tenantId, Long messageId, String channel, String templateCode,
                            String receiverAddr, Long receiverUserId, Integer retryCount, String error) {
        return new Dead(tenantId, messageId, channel, templateCode, receiverAddr, receiverUserId,
                retryCount, error, AT_MESSAGE);
    }

    public static Read read(Long tenantId, Long messageId, Long receiverUserId) {
        return new Read(tenantId, messageId, receiverUserId, AT_MESSAGE);
    }

    /** 消息发送成功. */
    @Getter
    public static class Sent extends NotificationEvent {
        private final Long messageId;
        private final String channel;
        private final String templateCode;
        private final String receiverAddr;
        private final Long receiverUserId;

        @JsonCreator
        public Sent(@JsonProperty("tenantId") Long tenantId,
                    @JsonProperty("messageId") Long messageId,
                    @JsonProperty("channel") String channel,
                    @JsonProperty("templateCode") String templateCode,
                    @JsonProperty("receiverAddr") String receiverAddr,
                    @JsonProperty("receiverUserId") Long receiverUserId,
                    @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateType);
            this.messageId = messageId;
            this.channel = channel;
            this.templateCode = templateCode;
            this.receiverAddr = receiverAddr;
            this.receiverUserId = receiverUserId;
        }

        @Override public String eventType() { return SENT; }
        @Override public String aggregateId() { return String.valueOf(messageId); }
    }

    /** 消息发送失败（进入重试）. */
    @Getter
    public static class Failed extends NotificationEvent {
        private final Long messageId;
        private final String channel;
        private final String templateCode;
        private final String receiverAddr;
        private final Long receiverUserId;
        private final Integer retryCount;
        private final String error;

        @JsonCreator
        public Failed(@JsonProperty("tenantId") Long tenantId,
                      @JsonProperty("messageId") Long messageId,
                      @JsonProperty("channel") String channel,
                      @JsonProperty("templateCode") String templateCode,
                      @JsonProperty("receiverAddr") String receiverAddr,
                      @JsonProperty("receiverUserId") Long receiverUserId,
                      @JsonProperty("retryCount") Integer retryCount,
                      @JsonProperty("error") String error,
                      @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateType);
            this.messageId = messageId;
            this.channel = channel;
            this.templateCode = templateCode;
            this.receiverAddr = receiverAddr;
            this.receiverUserId = receiverUserId;
            this.retryCount = retryCount;
            this.error = error;
        }

        @Override public String eventType() { return FAILED; }
        @Override public String aggregateId() { return String.valueOf(messageId); }
    }

    /** 重试耗尽进入死信. */
    @Getter
    public static class Dead extends NotificationEvent {
        private final Long messageId;
        private final String channel;
        private final String templateCode;
        private final String receiverAddr;
        private final Long receiverUserId;
        private final Integer retryCount;
        private final String error;

        @JsonCreator
        public Dead(@JsonProperty("tenantId") Long tenantId,
                    @JsonProperty("messageId") Long messageId,
                    @JsonProperty("channel") String channel,
                    @JsonProperty("templateCode") String templateCode,
                    @JsonProperty("receiverAddr") String receiverAddr,
                    @JsonProperty("receiverUserId") Long receiverUserId,
                    @JsonProperty("retryCount") Integer retryCount,
                    @JsonProperty("error") String error,
                    @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateType);
            this.messageId = messageId;
            this.channel = channel;
            this.templateCode = templateCode;
            this.receiverAddr = receiverAddr;
            this.receiverUserId = receiverUserId;
            this.retryCount = retryCount;
            this.error = error;
        }

        @Override public String eventType() { return DEAD; }
        @Override public String aggregateId() { return String.valueOf(messageId); }
    }

    /** 站内消息已读. */
    @Getter
    public static class Read extends NotificationEvent {
        private final Long messageId;
        private final Long receiverUserId;

        @JsonCreator
        public Read(@JsonProperty("tenantId") Long tenantId,
                    @JsonProperty("messageId") Long messageId,
                    @JsonProperty("receiverUserId") Long receiverUserId,
                    @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateType);
            this.messageId = messageId;
            this.receiverUserId = receiverUserId;
        }

        @Override public String eventType() { return READ; }
        @Override public String aggregateId() { return String.valueOf(messageId); }
    }
}
