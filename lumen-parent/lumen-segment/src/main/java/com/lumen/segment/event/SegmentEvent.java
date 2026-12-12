package com.lumen.segment.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.segment.SegmentErrorCode;
import com.lumen.segment.SegmentException;
import lombok.Getter;

/** 多式联运段域事件家族：一键一类，避免 outbox 注册表碰撞. */
@Getter
public abstract class SegmentEvent extends DomainEvent {
    // 段生命周期 (8)
    public static final String CREATED = "segment.created";
    public static final String PICKED = "segment.picked";
    public static final String DEPARTED = "segment.departed";
    public static final String IN_TRANSIT = "segment.in_transit";
    public static final String ARRIVED = "segment.arrived";
    public static final String DELIVERED = "segment.delivered";
    public static final String EXCEPTION = "segment.exception";
    public static final String CANCELLED = "segment.cancelled";
    // 段间交接 (4)
    public static final String HANDOVER_ARRIVED = "segment.handover.arrived";
    public static final String HANDOVER_LOADING = "segment.handover.loading";
    public static final String HANDOVER_TRANSFERRED = "segment.handover.transferred";
    public static final String HANDOVER_DEPARTED = "segment.handover.departed";

    private final Long tenantId;
    private final Long aggregateId;
    private final Long orderId;
    private final String reason;
    private final String aggregateType;

    protected SegmentEvent(Long tenantId, Long aggregateId, Long orderId,
                           String reason, String aggregateType) {
        this.tenantId = tenantId;
        this.aggregateId = aggregateId;
        this.orderId = orderId;
        this.reason = reason;
        this.aggregateType = aggregateType;
    }

    @Override public String aggregateType() { return aggregateType; }
    @Override public String aggregateId() { return String.valueOf(aggregateId); }
    @Override public Long tenantId() { return tenantId; }

    public static SegmentEvent of(String eventType, Long tenantId, Long aggregateId,
                                  Long orderId, String reason) {
        String type = aggregateTypeOf(eventType);
        return switch (eventType) {
            case CREATED -> new Created(tenantId, aggregateId, orderId, reason, type);
            case PICKED -> new Picked(tenantId, aggregateId, orderId, reason, type);
            case DEPARTED -> new Departed(tenantId, aggregateId, orderId, reason, type);
            case IN_TRANSIT -> new InTransit(tenantId, aggregateId, orderId, reason, type);
            case ARRIVED -> new Arrived(tenantId, aggregateId, orderId, reason, type);
            case DELIVERED -> new Delivered(tenantId, aggregateId, orderId, reason, type);
            case EXCEPTION -> new ExceptionRaised(tenantId, aggregateId, orderId, reason, type);
            case CANCELLED -> new Cancelled(tenantId, aggregateId, orderId, reason, type);
            case HANDOVER_ARRIVED -> new HandoverArrived(tenantId, aggregateId, orderId, reason, type);
            case HANDOVER_LOADING -> new HandoverLoading(tenantId, aggregateId, orderId, reason, type);
            case HANDOVER_TRANSFERRED -> new HandoverTransferred(tenantId, aggregateId, orderId, reason, type);
            case HANDOVER_DEPARTED -> new HandoverDeparted(tenantId, aggregateId, orderId, reason, type);
            default -> throw new SegmentException(SegmentErrorCode.PARAM_INVALID,
                    "未知事件类型: " + eventType);
        };
    }

    private static String aggregateTypeOf(String eventType) {
        if (eventType == null) return "SEGMENT";
        return eventType.startsWith("segment.handover.") ? "HANDOVER" : "SEGMENT";
    }

    public abstract static class Common extends SegmentEvent {
        protected Common(Long tenantId, Long aggregateId, Long orderId, String reason,
                         String aggregateType) {
            super(tenantId, aggregateId, orderId, reason, aggregateType);
        }
    }

    public static class Created extends Common {
        @JsonCreator         public Created(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                       @JsonProperty("orderId") Long o, @JsonProperty("reason") String r,
                       @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return CREATED; }
    }
    public static class Picked extends Common {
        @JsonCreator         public Picked(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                      @JsonProperty("orderId") Long o, @JsonProperty("reason") String r,
                      @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return PICKED; }
    }
    public static class Departed extends Common {
        @JsonCreator         public Departed(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                        @JsonProperty("orderId") Long o, @JsonProperty("reason") String r,
                        @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return DEPARTED; }
    }
    public static class InTransit extends Common {
        @JsonCreator         public InTransit(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                         @JsonProperty("orderId") Long o, @JsonProperty("reason") String r,
                         @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return IN_TRANSIT; }
    }
    public static class Arrived extends Common {
        @JsonCreator         public Arrived(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                       @JsonProperty("orderId") Long o, @JsonProperty("reason") String r,
                       @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return ARRIVED; }
    }
    public static class Delivered extends Common {
        @JsonCreator         public Delivered(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                         @JsonProperty("orderId") Long o, @JsonProperty("reason") String r,
                         @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return DELIVERED; }
    }
    public static class ExceptionRaised extends Common {
        @JsonCreator         public ExceptionRaised(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                               @JsonProperty("orderId") Long o, @JsonProperty("reason") String r,
                               @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return EXCEPTION; }
    }
    public static class Cancelled extends Common {
        @JsonCreator         public Cancelled(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                         @JsonProperty("orderId") Long o, @JsonProperty("reason") String r,
                         @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return CANCELLED; }
    }
    public static class HandoverArrived extends Common {
        @JsonCreator         public HandoverArrived(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                               @JsonProperty("orderId") Long o, @JsonProperty("reason") String r,
                               @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return HANDOVER_ARRIVED; }
    }
    public static class HandoverLoading extends Common {
        @JsonCreator         public HandoverLoading(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                               @JsonProperty("orderId") Long o, @JsonProperty("reason") String r,
                               @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return HANDOVER_LOADING; }
    }
    public static class HandoverTransferred extends Common {
        @JsonCreator         public HandoverTransferred(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                                   @JsonProperty("orderId") Long o, @JsonProperty("reason") String r,
                                   @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return HANDOVER_TRANSFERRED; }
    }
    public static class HandoverDeparted extends Common {
        @JsonCreator         public HandoverDeparted(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                                @JsonProperty("orderId") Long o, @JsonProperty("reason") String r,
                                @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return HANDOVER_DEPARTED; }
    }
}
