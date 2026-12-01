package com.lumen.quotation.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.lumen.extension.outbox.DomainEvent;
import lombok.Getter;

/**
 * 报价域事件家族：共用字段与构造器，8 个 eventType 各一个子类。
 *
 * <p>为什么不一个 class 对多个注册键：bootstrap 的 {@code OutboxEventTypeRegistryTest}
 * 逐键断言「key == 实例.eventType()」，单类多键必然失败；8 个子类也让 dispatcher 的
 * 反序列化目标无歧义。字段与构造器保持完全一致，便于新增动作时复制。
 */
@Getter
public abstract class QuotationEvent extends DomainEvent {
    public static final String SUBMITTED = "quotation.submitted";
    public static final String APPROVED = "quotation.approved";
    public static final String ISSUED = "quotation.issued";
    public static final String ACCEPTED = "quotation.accepted";
    public static final String REJECTED = "quotation.rejected";
    public static final String EXPIRED = "quotation.expired";
    public static final String WITHDRAWN = "quotation.withdrawn";
    public static final String VOIDED = "quotation.voided";

    private final Long tenantId;
    private final Long quotationId;
    private final Long inquiryId;
    private final Long customerId;
    private final String reason;

    protected QuotationEvent(Long tenantId, Long quotationId, Long inquiryId,
                             Long customerId, String reason) {
        this.tenantId = tenantId;
        this.quotationId = quotationId;
        this.inquiryId = inquiryId;
        this.customerId = customerId;
        this.reason = reason;
    }

    /** 按 eventType 造出对应子类，避免调用方 switch 两次. */
    public static QuotationEvent of(String eventType, Long tenantId, Long quotationId,
                                    Long inquiryId, Long customerId, String reason) {
        return switch (eventType) {
            case SUBMITTED -> new Submitted(tenantId, quotationId, inquiryId, customerId, reason);
            case APPROVED -> new Approved(tenantId, quotationId, inquiryId, customerId, reason);
            case ISSUED -> new Issued(tenantId, quotationId, inquiryId, customerId, reason);
            case ACCEPTED -> new Accepted(tenantId, quotationId, inquiryId, customerId, reason);
            case REJECTED -> new Rejected(tenantId, quotationId, inquiryId, customerId, reason);
            case EXPIRED -> new Expired(tenantId, quotationId, inquiryId, customerId, reason);
            case WITHDRAWN -> new Withdrawn(tenantId, quotationId, inquiryId, customerId, reason);
            case VOIDED -> new Voided(tenantId, quotationId, inquiryId, customerId, reason);
            default -> throw new IllegalArgumentException("Unknown quotation event type: " + eventType);
        };
    }

    @Override public String aggregateType() { return "QUOTATION"; }
    @Override public String aggregateId() { return String.valueOf(quotationId); }
    @Override public Long tenantId() { return tenantId; }

    private abstract static class Common extends QuotationEvent {
        protected Common(Long tenantId, Long quotationId, Long inquiryId,
                         Long customerId, String reason) {
            super(tenantId, quotationId, inquiryId, customerId, reason);
        }
    }

    @Getter
    public static class Submitted extends Common {
        @JsonCreator
        public Submitted(@JsonProperty("tenantId") Long tenantId,
                         @JsonProperty("quotationId") Long quotationId,
                         @JsonProperty("inquiryId") Long inquiryId,
                         @JsonProperty("customerId") Long customerId,
                         @JsonProperty("reason") String reason) {
            super(tenantId, quotationId, inquiryId, customerId, reason);
        }
        @Override public String eventType() { return SUBMITTED; }
    }

    @Getter
    public static class Approved extends Common {
        @JsonCreator
        public Approved(@JsonProperty("tenantId") Long tenantId,
                        @JsonProperty("quotationId") Long quotationId,
                        @JsonProperty("inquiryId") Long inquiryId,
                        @JsonProperty("customerId") Long customerId,
                        @JsonProperty("reason") String reason) {
            super(tenantId, quotationId, inquiryId, customerId, reason);
        }
        @Override public String eventType() { return APPROVED; }
    }

    @Getter
    public static class Issued extends Common {
        @JsonCreator
        public Issued(@JsonProperty("tenantId") Long tenantId,
                      @JsonProperty("quotationId") Long quotationId,
                      @JsonProperty("inquiryId") Long inquiryId,
                      @JsonProperty("customerId") Long customerId,
                      @JsonProperty("reason") String reason) {
            super(tenantId, quotationId, inquiryId, customerId, reason);
        }
        @Override public String eventType() { return ISSUED; }
    }

    @Getter
    public static class Accepted extends Common {
        @JsonCreator
        public Accepted(@JsonProperty("tenantId") Long tenantId,
                        @JsonProperty("quotationId") Long quotationId,
                        @JsonProperty("inquiryId") Long inquiryId,
                        @JsonProperty("customerId") Long customerId,
                        @JsonProperty("reason") String reason) {
            super(tenantId, quotationId, inquiryId, customerId, reason);
        }
        @Override public String eventType() { return ACCEPTED; }
    }

    @Getter
    public static class Rejected extends Common {
        @JsonCreator
        public Rejected(@JsonProperty("tenantId") Long tenantId,
                        @JsonProperty("quotationId") Long quotationId,
                        @JsonProperty("inquiryId") Long inquiryId,
                        @JsonProperty("customerId") Long customerId,
                        @JsonProperty("reason") String reason) {
            super(tenantId, quotationId, inquiryId, customerId, reason);
        }
        @Override public String eventType() { return REJECTED; }
    }

    @Getter
    public static class Expired extends Common {
        @JsonCreator
        public Expired(@JsonProperty("tenantId") Long tenantId,
                       @JsonProperty("quotationId") Long quotationId,
                       @JsonProperty("inquiryId") Long inquiryId,
                       @JsonProperty("customerId") Long customerId,
                       @JsonProperty("reason") String reason) {
            super(tenantId, quotationId, inquiryId, customerId, reason);
        }
        @Override public String eventType() { return EXPIRED; }
    }

    @Getter
    public static class Withdrawn extends Common {
        @JsonCreator
        public Withdrawn(@JsonProperty("tenantId") Long tenantId,
                         @JsonProperty("quotationId") Long quotationId,
                         @JsonProperty("inquiryId") Long inquiryId,
                         @JsonProperty("customerId") Long customerId,
                         @JsonProperty("reason") String reason) {
            super(tenantId, quotationId, inquiryId, customerId, reason);
        }
        @Override public String eventType() { return WITHDRAWN; }
    }

    @Getter
    public static class Voided extends Common {
        @JsonCreator
        public Voided(@JsonProperty("tenantId") Long tenantId,
                      @JsonProperty("quotationId") Long quotationId,
                      @JsonProperty("inquiryId") Long inquiryId,
                      @JsonProperty("customerId") Long customerId,
                      @JsonProperty("reason") String reason) {
            super(tenantId, quotationId, inquiryId, customerId, reason);
        }
        @Override public String eventType() { return VOIDED; }
    }
}
