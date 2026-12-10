package com.lumen.tracking.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.tracking.TrackingErrorCode;
import com.lumen.tracking.TrackingException;
import lombok.Getter;

/**
 * 跟踪域事件家族：共用字段与构造器，每个 eventType 一个子类。
 *
 * <p>单类多键会撞 bootstrap 的 {@code OutboxEventTypeRegistryTest} 逐键断言，故必须一键一类。
 * <p>设计文档里的 {@code milestone.reached} / {@code exception.escalated} / {@code ticket.created}
 * 已被订舱与 dispatch/CS 占用，本域统一改用 {@code tracking.*} / {@code eta.*} 前缀。
 */
@Getter
public abstract class TrackingEvent extends DomainEvent {
    public static final String NORMALIZED = "tracking.normalized";
    public static final String PUBLISHED = "tracking.published";
    public static final String DISCARDED = "tracking.discarded";
    public static final String MILESTONE_REACHED = "tracking.milestone_reached";
    public static final String EXCEPTION_CREATED = "tracking.exception_created";
    public static final String EXCEPTION_ASSIGNED = "tracking.exception_assigned";
    public static final String EXCEPTION_ESCALATED = "tracking.exception_escalated";
    public static final String EXCEPTION_TICKETED = "tracking.exception_ticketed";
    public static final String EXCEPTION_RESOLVED = "tracking.exception_resolved";
    public static final String EXCEPTION_CLOSED = "tracking.exception_closed";
    public static final String EXCEPTION_REOPENED = "tracking.exception_reopened";
    public static final String ETA_GENERATED = "eta.generated";
    public static final String ETA_UPDATED = "eta.updated";
    public static final String ETA_STALE = "eta.stale";
    public static final String ETA_CONFIRMED = "eta.confirmed";

    private final Long tenantId;
    private final Long aggregateId;
    private final Long orderId;
    private final String mileCode;
    private final String reason;
    private final String aggregateType;

    protected TrackingEvent(Long tenantId, Long aggregateId, Long orderId,
                            String mileCode, String reason, String aggregateType) {
        this.tenantId = tenantId;
        this.aggregateId = aggregateId;
        this.orderId = orderId;
        this.mileCode = mileCode;
        this.reason = reason;
        this.aggregateType = aggregateType;
    }

    public static TrackingEvent of(String eventType, Long tenantId, Long aggregateId,
                                   Long orderId, String mileCode, String reason) {
        String type = aggregateTypeOf(eventType);
        return switch (eventType) {
            case NORMALIZED -> new Normalized(tenantId, aggregateId, orderId, mileCode, reason, type);
            case PUBLISHED -> new Published(tenantId, aggregateId, orderId, mileCode, reason, type);
            case DISCARDED -> new Discarded(tenantId, aggregateId, orderId, mileCode, reason, type);
            case MILESTONE_REACHED -> new MilestoneReached(tenantId, aggregateId, orderId, mileCode, reason, type);
            case EXCEPTION_CREATED -> new ExceptionCreated(tenantId, aggregateId, orderId, mileCode, reason, type);
            case EXCEPTION_ASSIGNED -> new ExceptionAssigned(tenantId, aggregateId, orderId, mileCode, reason, type);
            case EXCEPTION_ESCALATED -> new ExceptionEscalated(tenantId, aggregateId, orderId, mileCode, reason, type);
            case EXCEPTION_TICKETED -> new ExceptionTicketed(tenantId, aggregateId, orderId, mileCode, reason, type);
            case EXCEPTION_RESOLVED -> new ExceptionResolved(tenantId, aggregateId, orderId, mileCode, reason, type);
            case EXCEPTION_CLOSED -> new ExceptionClosed(tenantId, aggregateId, orderId, mileCode, reason, type);
            case EXCEPTION_REOPENED -> new ExceptionReopened(tenantId, aggregateId, orderId, mileCode, reason, type);
            case ETA_GENERATED -> new EtaGenerated(tenantId, aggregateId, orderId, mileCode, reason, type);
            case ETA_UPDATED -> new EtaUpdated(tenantId, aggregateId, orderId, mileCode, reason, type);
            case ETA_STALE -> new EtaStale(tenantId, aggregateId, orderId, mileCode, reason, type);
            case ETA_CONFIRMED -> new EtaConfirmed(tenantId, aggregateId, orderId, mileCode, reason, type);
            default -> throw new TrackingException(TrackingErrorCode.PARAM_INVALID,
                    "Unknown tracking event type: " + eventType);
        };
    }

    private static String aggregateTypeOf(String eventType) {
        return switch (eventType) {
            case NORMALIZED, PUBLISHED, DISCARDED -> "TRACKING";
            case MILESTONE_REACHED -> "MILESTONE";
            case EXCEPTION_CREATED, EXCEPTION_ASSIGNED, EXCEPTION_ESCALATED,
                 EXCEPTION_TICKETED, EXCEPTION_RESOLVED, EXCEPTION_CLOSED,
                 EXCEPTION_REOPENED -> "EXCEPTION";
            case ETA_GENERATED, ETA_UPDATED, ETA_STALE, ETA_CONFIRMED -> "ETA";
            default -> throw new TrackingException(TrackingErrorCode.PARAM_INVALID,
                    "Unknown tracking event type: " + eventType);
        };
    }

    @Override public String aggregateType() { return aggregateType; }
    @Override public String aggregateId() { return String.valueOf(aggregateId); }
    @Override public Long tenantId() { return tenantId; }

    /** 所有子类的共用构造器参数模板，避免 15 份重复字段声明. */
    private abstract static class Common extends TrackingEvent {
        protected Common(Long tenantId, Long aggregateId, Long orderId,
                         String mileCode, String reason, String aggregateType) {
            super(tenantId, aggregateId, orderId, mileCode, reason, aggregateType);
        }
    }

    public static class Normalized extends Common {
        @JsonCreator public Normalized(@JsonProperty("tenantId") Long tenantId,
                          @JsonProperty("aggregateId") Long aggregateId,
                          @JsonProperty("orderId") Long orderId,
                          @JsonProperty("mileCode") String mileCode,
                          @JsonProperty("reason") String reason,
                          @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, orderId, mileCode, reason, aggregateType);
        }
        @Override public String eventType() { return NORMALIZED; }
    }

    public static class Published extends Common {
        @JsonCreator public Published(@JsonProperty("tenantId") Long tenantId,
                                      @JsonProperty("aggregateId") Long aggregateId,
                                      @JsonProperty("orderId") Long orderId,
                                      @JsonProperty("mileCode") String mileCode,
                                      @JsonProperty("reason") String reason,
                                      @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, orderId, mileCode, reason, aggregateType);
        }
        @Override public String eventType() { return PUBLISHED; }
    }

    public static class Discarded extends Common {
        @JsonCreator public Discarded(@JsonProperty("tenantId") Long tenantId,
                                      @JsonProperty("aggregateId") Long aggregateId,
                                      @JsonProperty("orderId") Long orderId,
                                      @JsonProperty("mileCode") String mileCode,
                                      @JsonProperty("reason") String reason,
                                      @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, orderId, mileCode, reason, aggregateType);
        }
        @Override public String eventType() { return DISCARDED; }
    }

    public static class MilestoneReached extends Common {
        @JsonCreator public MilestoneReached(@JsonProperty("tenantId") Long tenantId,
                                             @JsonProperty("aggregateId") Long aggregateId,
                                             @JsonProperty("orderId") Long orderId,
                                             @JsonProperty("mileCode") String mileCode,
                                             @JsonProperty("reason") String reason,
                                             @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, orderId, mileCode, reason, aggregateType);
        }
        @Override public String eventType() { return MILESTONE_REACHED; }
    }

    public static class ExceptionCreated extends Common {
        @JsonCreator public ExceptionCreated(@JsonProperty("tenantId") Long tenantId,
                                             @JsonProperty("aggregateId") Long aggregateId,
                                             @JsonProperty("orderId") Long orderId,
                                             @JsonProperty("mileCode") String mileCode,
                                             @JsonProperty("reason") String reason,
                                             @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, orderId, mileCode, reason, aggregateType);
        }
        @Override public String eventType() { return EXCEPTION_CREATED; }
    }

    public static class ExceptionAssigned extends Common {
        @JsonCreator public ExceptionAssigned(@JsonProperty("tenantId") Long tenantId,
                                              @JsonProperty("aggregateId") Long aggregateId,
                                              @JsonProperty("orderId") Long orderId,
                                              @JsonProperty("mileCode") String mileCode,
                                              @JsonProperty("reason") String reason,
                                              @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, orderId, mileCode, reason, aggregateType);
        }
        @Override public String eventType() { return EXCEPTION_ASSIGNED; }
    }

    public static class ExceptionEscalated extends Common {
        @JsonCreator public ExceptionEscalated(@JsonProperty("tenantId") Long tenantId,
                                               @JsonProperty("aggregateId") Long aggregateId,
                                               @JsonProperty("orderId") Long orderId,
                                               @JsonProperty("mileCode") String mileCode,
                                               @JsonProperty("reason") String reason,
                                               @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, orderId, mileCode, reason, aggregateType);
        }
        @Override public String eventType() { return EXCEPTION_ESCALATED; }
    }

    public static class ExceptionTicketed extends Common {
        @JsonCreator public ExceptionTicketed(@JsonProperty("tenantId") Long tenantId,
                                              @JsonProperty("aggregateId") Long aggregateId,
                                              @JsonProperty("orderId") Long orderId,
                                              @JsonProperty("mileCode") String mileCode,
                                              @JsonProperty("reason") String reason,
                                              @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, orderId, mileCode, reason, aggregateType);
        }
        @Override public String eventType() { return EXCEPTION_TICKETED; }
    }

    public static class ExceptionResolved extends Common {
        @JsonCreator public ExceptionResolved(@JsonProperty("tenantId") Long tenantId,
                                              @JsonProperty("aggregateId") Long aggregateId,
                                              @JsonProperty("orderId") Long orderId,
                                              @JsonProperty("mileCode") String mileCode,
                                              @JsonProperty("reason") String reason,
                                              @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, orderId, mileCode, reason, aggregateType);
        }
        @Override public String eventType() { return EXCEPTION_RESOLVED; }
    }

    public static class ExceptionClosed extends Common {
        @JsonCreator public ExceptionClosed(@JsonProperty("tenantId") Long tenantId,
                                            @JsonProperty("aggregateId") Long aggregateId,
                                            @JsonProperty("orderId") Long orderId,
                                            @JsonProperty("mileCode") String mileCode,
                                            @JsonProperty("reason") String reason,
                                            @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, orderId, mileCode, reason, aggregateType);
        }
        @Override public String eventType() { return EXCEPTION_CLOSED; }
    }

    public static class ExceptionReopened extends Common {
        @JsonCreator public ExceptionReopened(@JsonProperty("tenantId") Long tenantId,
                                              @JsonProperty("aggregateId") Long aggregateId,
                                              @JsonProperty("orderId") Long orderId,
                                              @JsonProperty("mileCode") String mileCode,
                                              @JsonProperty("reason") String reason,
                                              @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, orderId, mileCode, reason, aggregateType);
        }
        @Override public String eventType() { return EXCEPTION_REOPENED; }
    }

    public static class EtaGenerated extends Common {
        @JsonCreator public EtaGenerated(@JsonProperty("tenantId") Long tenantId,
                                         @JsonProperty("aggregateId") Long aggregateId,
                                         @JsonProperty("orderId") Long orderId,
                                         @JsonProperty("mileCode") String mileCode,
                                         @JsonProperty("reason") String reason,
                                         @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, orderId, mileCode, reason, aggregateType);
        }
        @Override public String eventType() { return ETA_GENERATED; }
    }

    public static class EtaUpdated extends Common {
        @JsonCreator public EtaUpdated(@JsonProperty("tenantId") Long tenantId,
                                       @JsonProperty("aggregateId") Long aggregateId,
                                       @JsonProperty("orderId") Long orderId,
                                       @JsonProperty("mileCode") String mileCode,
                                       @JsonProperty("reason") String reason,
                                       @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, orderId, mileCode, reason, aggregateType);
        }
        @Override public String eventType() { return ETA_UPDATED; }
    }

    public static class EtaStale extends Common {
        @JsonCreator public EtaStale(@JsonProperty("tenantId") Long tenantId,
                                     @JsonProperty("aggregateId") Long aggregateId,
                                     @JsonProperty("orderId") Long orderId,
                                     @JsonProperty("mileCode") String mileCode,
                                     @JsonProperty("reason") String reason,
                                     @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, orderId, mileCode, reason, aggregateType);
        }
        @Override public String eventType() { return ETA_STALE; }
    }

    public static class EtaConfirmed extends Common {
        @JsonCreator public EtaConfirmed(@JsonProperty("tenantId") Long tenantId,
                                         @JsonProperty("aggregateId") Long aggregateId,
                                         @JsonProperty("orderId") Long orderId,
                                         @JsonProperty("mileCode") String mileCode,
                                         @JsonProperty("reason") String reason,
                                         @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, orderId, mileCode, reason, aggregateType);
        }
        @Override public String eventType() { return ETA_CONFIRMED; }
    }
}
