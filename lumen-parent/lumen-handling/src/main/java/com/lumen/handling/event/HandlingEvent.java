package com.lumen.handling.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.handling.HandlingErrorCode;
import com.lumen.handling.HandlingException;
import lombok.Getter;

/** 装卸转运域事件家族：一键一类，避免 outbox 注册表碰撞. */
@Getter
public abstract class HandlingEvent extends DomainEvent {
    // 转运任务 (5)
    public static final String TS_ARRIVED = "ts.arrived";
    public static final String TS_LOADING = "ts.loading";
    public static final String TS_TRANSFERRED = "ts.transferred";
    public static final String TS_DEPARTED = "ts.departed";
    public static final String TS_EXCEPTION = "ts.exception";
    // 装卸作业 (3)
    public static final String HD_STARTED = "hd.started";
    public static final String HD_COMPLETED = "hd.completed";
    public static final String HD_EXC = "hd.exc";
    // 资源 (2)
    public static final String RESOURCE_OCCUPIED = "resource.occupied";
    public static final String RESOURCE_RELEASED = "resource.released";

    private final Long tenantId;
    private final Long aggregateId;
    private final Long orderId;
    private final String reason;
    private final String aggregateType;

    protected HandlingEvent(Long tenantId, Long aggregateId, Long orderId,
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

    public static HandlingEvent of(String eventType, Long tenantId, Long aggregateId,
                                   Long orderId, String reason) {
        String type = aggregateTypeOf(eventType);
        return switch (eventType) {
            case TS_ARRIVED -> new TsArrived(tenantId, aggregateId, orderId, reason, type);
            case TS_LOADING -> new TsLoading(tenantId, aggregateId, orderId, reason, type);
            case TS_TRANSFERRED -> new TsTransferred(tenantId, aggregateId, orderId, reason, type);
            case TS_DEPARTED -> new TsDeparted(tenantId, aggregateId, orderId, reason, type);
            case TS_EXCEPTION -> new TsException(tenantId, aggregateId, orderId, reason, type);
            case HD_STARTED -> new HdStarted(tenantId, aggregateId, orderId, reason, type);
            case HD_COMPLETED -> new HdCompleted(tenantId, aggregateId, orderId, reason, type);
            case HD_EXC -> new HdExc(tenantId, aggregateId, orderId, reason, type);
            case RESOURCE_OCCUPIED -> new ResourceOccupied(tenantId, aggregateId, orderId, reason, type);
            case RESOURCE_RELEASED -> new ResourceReleased(tenantId, aggregateId, orderId, reason, type);
            default -> throw new HandlingException(HandlingErrorCode.PARAM_INVALID,
                    "未知事件类型: " + eventType);
        };
    }

    private static String aggregateTypeOf(String eventType) {
        if (eventType == null) return "TASK";
        if (eventType.startsWith("hd.")) return "HANDLING_ORDER";
        if (eventType.startsWith("resource.")) return "RESOURCE";
        return "TASK";
    }

    public abstract static class Common extends HandlingEvent {
        protected Common(Long t, Long a, Long o, String r, String at) { super(t, a, o, r, at); }
    }

    public static class TsArrived extends Common {
        @JsonCreator public TsArrived(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("orderId") Long o, @JsonProperty("reason") String r, @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return TS_ARRIVED; }
    }
    public static class TsLoading extends Common {
        @JsonCreator public TsLoading(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("orderId") Long o, @JsonProperty("reason") String r, @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return TS_LOADING; }
    }
    public static class TsTransferred extends Common {
        @JsonCreator public TsTransferred(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("orderId") Long o, @JsonProperty("reason") String r, @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return TS_TRANSFERRED; }
    }
    public static class TsDeparted extends Common {
        @JsonCreator public TsDeparted(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("orderId") Long o, @JsonProperty("reason") String r, @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return TS_DEPARTED; }
    }
    public static class TsException extends Common {
        @JsonCreator public TsException(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("orderId") Long o, @JsonProperty("reason") String r, @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return TS_EXCEPTION; }
    }
    public static class HdStarted extends Common {
        @JsonCreator public HdStarted(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("orderId") Long o, @JsonProperty("reason") String r, @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return HD_STARTED; }
    }
    public static class HdCompleted extends Common {
        @JsonCreator public HdCompleted(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("orderId") Long o, @JsonProperty("reason") String r, @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return HD_COMPLETED; }
    }
    public static class HdExc extends Common {
        @JsonCreator public HdExc(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("orderId") Long o, @JsonProperty("reason") String r, @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return HD_EXC; }
    }
    public static class ResourceOccupied extends Common {
        @JsonCreator public ResourceOccupied(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("orderId") Long o, @JsonProperty("reason") String r, @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return RESOURCE_OCCUPIED; }
    }
    public static class ResourceReleased extends Common {
        @JsonCreator public ResourceReleased(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("orderId") Long o, @JsonProperty("reason") String r, @JsonProperty("aggregateType") String at) { super(t, a, o, r, at); }
        @Override public String eventType() { return RESOURCE_RELEASED; }
    }
}
