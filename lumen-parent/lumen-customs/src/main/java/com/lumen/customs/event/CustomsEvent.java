package com.lumen.customs.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.lumen.customs.CustomsErrorCode;
import com.lumen.customs.CustomsException;
import com.lumen.extension.outbox.DomainEvent;
import lombok.Getter;

/** 报关域事件家族：一键一类，避免 outbox 注册表碰撞. */
@Getter
public abstract class CustomsEvent extends DomainEvent {
    public static final String PRE_SUBMIT = "customs.pre_submit";
    public static final String SUBMITTED = "customs.submitted";
    public static final String INSPECTING = "customs.inspecting";
    public static final String RELEASED = "customs.released";
    public static final String REJECTED = "customs.rejected";
    public static final String INSPECTION_EXCEPTION = "customs.inspection_exception";
    public static final String CLOSED = "customs.closed";
    public static final String CANCELLED = "customs.cancelled";
    public static final String VOIDED = "customs.voided";
    public static final String RETURNED = "customs.returned";

    private final Long tenantId;
    private final Long aggregateId;
    private final Long orderId;
    private final String hsCode;
    private final String reason;
    private final String aggregateType;

    protected CustomsEvent(Long tenantId, Long aggregateId, Long orderId,
                           String hsCode, String reason, String aggregateType) {
        this.tenantId = tenantId;
        this.aggregateId = aggregateId;
        this.orderId = orderId;
        this.hsCode = hsCode;
        this.reason = reason;
        this.aggregateType = aggregateType;
    }

    public static CustomsEvent of(String eventType, Long tenantId, Long aggregateId,
                                  Long orderId, String hsCode, String reason) {
        String type = aggregateTypeOf(eventType);
        return switch (eventType) {
            case PRE_SUBMIT -> new PreSubmit(tenantId, aggregateId, orderId, hsCode, reason, type);
            case SUBMITTED -> new Submitted(tenantId, aggregateId, orderId, hsCode, reason, type);
            case INSPECTING -> new Inspecting(tenantId, aggregateId, orderId, hsCode, reason, type);
            case RELEASED -> new Released(tenantId, aggregateId, orderId, hsCode, reason, type);
            case REJECTED -> new Rejected(tenantId, aggregateId, orderId, hsCode, reason, type);
            case INSPECTION_EXCEPTION -> new InspectionException(tenantId, aggregateId, orderId, hsCode, reason, type);
            case CLOSED -> new Closed(tenantId, aggregateId, orderId, hsCode, reason, type);
            case CANCELLED -> new Cancelled(tenantId, aggregateId, orderId, hsCode, reason, type);
            case VOIDED -> new Voided(tenantId, aggregateId, orderId, hsCode, reason, type);
            case RETURNED -> new Returned(tenantId, aggregateId, orderId, hsCode, reason, type);
            default -> throw new CustomsException(CustomsErrorCode.PARAM_INVALID,
                    "Unknown customs event type: " + eventType);
        };
    }

    private static String aggregateTypeOf(String eventType) {
        switch (eventType) {
            case PRE_SUBMIT, SUBMITTED, INSPECTING, RELEASED, REJECTED,
                 INSPECTION_EXCEPTION, CLOSED, CANCELLED, VOIDED, RETURNED -> { }
            default -> throw new CustomsException(CustomsErrorCode.PARAM_INVALID,
                    "Unknown customs event type: " + eventType);
        }
        return "CUSTOMS";
    }

    @Override public String aggregateType() { return aggregateType; }
    @Override public String aggregateId() { return String.valueOf(aggregateId); }
    @Override public Long tenantId() { return tenantId; }

    private abstract static class Common extends CustomsEvent {
        protected Common(Long tenantId, Long aggregateId, Long orderId,
                         String hsCode, String reason, String aggregateType) {
            super(tenantId, aggregateId, orderId, hsCode, reason, aggregateType);
        }
    }

    public static class PreSubmit extends Common {
        @JsonCreator public PreSubmit(@JsonProperty("tenantId") Long tenantId,
                                      @JsonProperty("aggregateId") Long aggregateId,
                                      @JsonProperty("orderId") Long orderId,
                                      @JsonProperty("hsCode") String hsCode,
                                      @JsonProperty("reason") String reason,
                                      @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, orderId, hsCode, reason, aggregateType);
        }
        @Override public String eventType() { return PRE_SUBMIT; }
    }

    public static class Submitted extends Common {
        @JsonCreator public Submitted(@JsonProperty("tenantId") Long tenantId,
                                      @JsonProperty("aggregateId") Long aggregateId,
                                      @JsonProperty("orderId") Long orderId,
                                      @JsonProperty("hsCode") String hsCode,
                                      @JsonProperty("reason") String reason,
                                      @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, orderId, hsCode, reason, aggregateType);
        }
        @Override public String eventType() { return SUBMITTED; }
    }

    public static class Inspecting extends Common {
        @JsonCreator public Inspecting(@JsonProperty("tenantId") Long tenantId,
                                       @JsonProperty("aggregateId") Long aggregateId,
                                       @JsonProperty("orderId") Long orderId,
                                       @JsonProperty("hsCode") String hsCode,
                                       @JsonProperty("reason") String reason,
                                       @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, orderId, hsCode, reason, aggregateType);
        }
        @Override public String eventType() { return INSPECTING; }
    }

    public static class Released extends Common {
        @JsonCreator public Released(@JsonProperty("tenantId") Long tenantId,
                                     @JsonProperty("aggregateId") Long aggregateId,
                                     @JsonProperty("orderId") Long orderId,
                                     @JsonProperty("hsCode") String hsCode,
                                     @JsonProperty("reason") String reason,
                                     @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, orderId, hsCode, reason, aggregateType);
        }
        @Override public String eventType() { return RELEASED; }
    }

    public static class Rejected extends Common {
        @JsonCreator public Rejected(@JsonProperty("tenantId") Long tenantId,
                                     @JsonProperty("aggregateId") Long aggregateId,
                                     @JsonProperty("orderId") Long orderId,
                                     @JsonProperty("hsCode") String hsCode,
                                     @JsonProperty("reason") String reason,
                                     @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, orderId, hsCode, reason, aggregateType);
        }
        @Override public String eventType() { return REJECTED; }
    }

    public static class InspectionException extends Common {
        @JsonCreator public InspectionException(@JsonProperty("tenantId") Long tenantId,
                                                @JsonProperty("aggregateId") Long aggregateId,
                                                @JsonProperty("orderId") Long orderId,
                                                @JsonProperty("hsCode") String hsCode,
                                                @JsonProperty("reason") String reason,
                                                @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, orderId, hsCode, reason, aggregateType);
        }
        @Override public String eventType() { return INSPECTION_EXCEPTION; }
    }

    public static class Closed extends Common {
        @JsonCreator public Closed(@JsonProperty("tenantId") Long tenantId,
                                   @JsonProperty("aggregateId") Long aggregateId,
                                   @JsonProperty("orderId") Long orderId,
                                   @JsonProperty("hsCode") String hsCode,
                                   @JsonProperty("reason") String reason,
                                   @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, orderId, hsCode, reason, aggregateType);
        }
        @Override public String eventType() { return CLOSED; }
    }

    public static class Cancelled extends Common {
        @JsonCreator public Cancelled(@JsonProperty("tenantId") Long tenantId,
                                      @JsonProperty("aggregateId") Long aggregateId,
                                      @JsonProperty("orderId") Long orderId,
                                      @JsonProperty("hsCode") String hsCode,
                                      @JsonProperty("reason") String reason,
                                      @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, orderId, hsCode, reason, aggregateType);
        }
        @Override public String eventType() { return CANCELLED; }
    }

    public static class Voided extends Common {
        @JsonCreator public Voided(@JsonProperty("tenantId") Long tenantId,
                                   @JsonProperty("aggregateId") Long aggregateId,
                                   @JsonProperty("orderId") Long orderId,
                                   @JsonProperty("hsCode") String hsCode,
                                   @JsonProperty("reason") String reason,
                                   @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, orderId, hsCode, reason, aggregateType);
        }
        @Override public String eventType() { return VOIDED; }
    }

    public static class Returned extends Common {
        @JsonCreator public Returned(@JsonProperty("tenantId") Long tenantId,
                                     @JsonProperty("aggregateId") Long aggregateId,
                                     @JsonProperty("orderId") Long orderId,
                                     @JsonProperty("hsCode") String hsCode,
                                     @JsonProperty("reason") String reason,
                                     @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, orderId, hsCode, reason, aggregateType);
        }
        @Override public String eventType() { return RETURNED; }
    }
}
