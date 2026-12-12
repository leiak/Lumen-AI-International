package com.lumen.reverse.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.reverse.ReverseErrorCode;
import com.lumen.reverse.ReverseException;
import lombok.Getter;

/** 逆向物流域事件家族：一键一类，避免 outbox 注册表碰撞. */
@Getter
public abstract class ReverseEvent extends DomainEvent {
    // 申请/审批 (4)
    public static final String RV_REQUESTED = "rv.requested";
    public static final String RV_APPROVED = "rv.approved";
    public static final String RV_REJECTED = "rv.rejected";
    public static final String RV_EXECUTING = "rv.executing";
    // 收货/质检 (3)
    public static final String RV_RECEIVED = "rv.received";
    public static final String RV_INSPECTING = "rv.inspecting";
    public static final String RV_PROCESSED = "rv.processed";
    // 处置 (3)
    public static final String RV_RESTOCK = "rv.restock";
    public static final String RV_REPAIR = "rv.repair";
    public static final String RV_SCRAP = "rv.scrap";
    // 退费/关单 (2)
    public static final String RV_REFUNDED = "rv.refunded";
    public static final String RV_CLOSED = "rv.closed";

    private final Long tenantId;
    private final Long aggregateId;
    private final Long orderId;
    private final String reason;
    private final String aggregateType;

    protected ReverseEvent(Long tenantId, Long aggregateId, Long orderId,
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

    public static ReverseEvent of(String eventType, Long tenantId, Long aggregateId,
                                  Long orderId, String reason) {
        String type = aggregateTypeOf(eventType);
        return switch (eventType) {
            case RV_REQUESTED -> new Requested(tenantId, aggregateId, orderId, reason, type);
            case RV_APPROVED -> new Approved(tenantId, aggregateId, orderId, reason, type);
            case RV_REJECTED -> new Rejected(tenantId, aggregateId, orderId, reason, type);
            case RV_EXECUTING -> new Executing(tenantId, aggregateId, orderId, reason, type);
            case RV_RECEIVED -> new Received(tenantId, aggregateId, orderId, reason, type);
            case RV_INSPECTING -> new Inspecting(tenantId, aggregateId, orderId, reason, type);
            case RV_PROCESSED -> new Processed(tenantId, aggregateId, orderId, reason, type);
            case RV_RESTOCK -> new Restock(tenantId, aggregateId, orderId, reason, type);
            case RV_REPAIR -> new Repair(tenantId, aggregateId, orderId, reason, type);
            case RV_SCRAP -> new Scrap(tenantId, aggregateId, orderId, reason, type);
            case RV_REFUNDED -> new Refunded(tenantId, aggregateId, orderId, reason, type);
            case RV_CLOSED -> new Closed(tenantId, aggregateId, orderId, reason, type);
            default -> throw new ReverseException(ReverseErrorCode.PARAM_INVALID,
                    "未知事件类型: " + eventType);
        };
    }

    private static String aggregateTypeOf(String eventType) {
        if (eventType == null) return "RETURN_REQUEST";
        if (eventType.equals(RV_RESTOCK) || eventType.equals(RV_REPAIR)
                || eventType.equals(RV_SCRAP)) return "RETURN_ORDER";
        if (eventType.equals(RV_RECEIVED) || eventType.equals(RV_INSPECTING)
                || eventType.equals(RV_CLOSED)) return "RETURN_ORDER";
        return "RETURN_REQUEST";
    }

    public abstract static class Common extends ReverseEvent {
        protected Common(Long t, Long a, Long o, String r, String at) { super(t, a, o, r, at); }
    }

    public static class Requested extends Common {
        @JsonCreator public Requested(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("orderId") Long o, @JsonProperty("reason") String r, @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return RV_REQUESTED; }
    }
    public static class Approved extends Common {
        @JsonCreator public Approved(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("orderId") Long o, @JsonProperty("reason") String r, @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return RV_APPROVED; }
    }
    public static class Rejected extends Common {
        @JsonCreator public Rejected(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("orderId") Long o, @JsonProperty("reason") String r, @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return RV_REJECTED; }
    }
    public static class Executing extends Common {
        @JsonCreator public Executing(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("orderId") Long o, @JsonProperty("reason") String r, @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return RV_EXECUTING; }
    }
    public static class Received extends Common {
        @JsonCreator public Received(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("orderId") Long o, @JsonProperty("reason") String r, @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return RV_RECEIVED; }
    }
    public static class Inspecting extends Common {
        @JsonCreator public Inspecting(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("orderId") Long o, @JsonProperty("reason") String r, @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return RV_INSPECTING; }
    }
    public static class Processed extends Common {
        @JsonCreator public Processed(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("orderId") Long o, @JsonProperty("reason") String r, @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return RV_PROCESSED; }
    }
    public static class Restock extends Common {
        @JsonCreator public Restock(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("orderId") Long o, @JsonProperty("reason") String r, @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return RV_RESTOCK; }
    }
    public static class Repair extends Common {
        @JsonCreator public Repair(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("orderId") Long o, @JsonProperty("reason") String r, @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return RV_REPAIR; }
    }
    public static class Scrap extends Common {
        @JsonCreator public Scrap(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("orderId") Long o, @JsonProperty("reason") String r, @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return RV_SCRAP; }
    }
    public static class Refunded extends Common {
        @JsonCreator public Refunded(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("orderId") Long o, @JsonProperty("reason") String r, @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return RV_REFUNDED; }
    }
    public static class Closed extends Common {
        @JsonCreator public Closed(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("orderId") Long o, @JsonProperty("reason") String r, @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return RV_CLOSED; }
    }
}
