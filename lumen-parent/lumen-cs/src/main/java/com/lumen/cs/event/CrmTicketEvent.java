package com.lumen.cs.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.lumen.cs.exception.CsErrorCode;
import com.lumen.cs.exception.CsException;
import com.lumen.extension.outbox.DomainEvent;
import lombok.Getter;

/**
 * CRM 服务工单事件家族（Iteration 4.61）：共用字段与构造器，每个 eventType 一个子类。
 *
 * <p>一键一类：bootstrap 的 OutboxEventTypeRegistryTest 会逐键断言注册表 key 等于
 * {@link DomainEvent#eventType()}，单类多键会撞断言。
 */
@Getter
public abstract class CrmTicketEvent extends DomainEvent {
    public static final String CREATED = "crm.ticket.created";
    public static final String ASSIGNED = "crm.ticket.assigned";
    public static final String STARTED = "crm.ticket.started";
    public static final String RESOLVED = "crm.ticket.resolved";
    public static final String CLOSED = "crm.ticket.closed";
    public static final String CANCELLED = "crm.ticket.cancelled";
    public static final String ESCALATED = "crm.ticket.escalated";
    public static final String RATED = "crm.ticket.rated";

    private final Long tenantId;
    private final Long ticketId;
    private final String ticketNo;
    private final String fromStatus;
    private final String toStatus;
    private final String priority;
    private final Long assigneeId;
    private final Long operatorId;
    private final String reason;

    protected CrmTicketEvent(Long tenantId, Long ticketId, String ticketNo, String fromStatus,
                             String toStatus, String priority, Long assigneeId, Long operatorId,
                             String reason) {
        this.tenantId = tenantId;
        this.ticketId = ticketId;
        this.ticketNo = ticketNo;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.priority = priority;
        this.assigneeId = assigneeId;
        this.operatorId = operatorId;
        this.reason = reason;
    }

    public static CrmTicketEvent of(String eventType, Long tenantId, Long ticketId, String ticketNo,
                                    String fromStatus, String toStatus, String priority,
                                    Long assigneeId, Long operatorId, String reason) {
        return switch (eventType) {
            case CREATED -> new Created(tenantId, ticketId, ticketNo, fromStatus, toStatus, priority, assigneeId, operatorId, reason);
            case ASSIGNED -> new Assigned(tenantId, ticketId, ticketNo, fromStatus, toStatus, priority, assigneeId, operatorId, reason);
            case STARTED -> new Started(tenantId, ticketId, ticketNo, fromStatus, toStatus, priority, assigneeId, operatorId, reason);
            case RESOLVED -> new Resolved(tenantId, ticketId, ticketNo, fromStatus, toStatus, priority, assigneeId, operatorId, reason);
            case CLOSED -> new Closed(tenantId, ticketId, ticketNo, fromStatus, toStatus, priority, assigneeId, operatorId, reason);
            case CANCELLED -> new Cancelled(tenantId, ticketId, ticketNo, fromStatus, toStatus, priority, assigneeId, operatorId, reason);
            case ESCALATED -> new Escalated(tenantId, ticketId, ticketNo, fromStatus, toStatus, priority, assigneeId, operatorId, reason);
            case RATED -> new Rated(tenantId, ticketId, ticketNo, fromStatus, toStatus, priority, assigneeId, operatorId, reason);
            default -> throw new CsException(CsErrorCode.TICKET_INVALID_PARAM,
                    "Unknown crm ticket event type: " + eventType);
        };
    }

    @Override public String aggregateType() { return "CRM_TICKET"; }
    @Override public String aggregateId() { return String.valueOf(ticketId); }
    @Override public Long tenantId() { return tenantId; }

    private abstract static class Common extends CrmTicketEvent {
        protected Common(Long tenantId, Long ticketId, String ticketNo, String fromStatus,
                         String toStatus, String priority, Long assigneeId, Long operatorId,
                         String reason) {
            super(tenantId, ticketId, ticketNo, fromStatus, toStatus, priority, assigneeId, operatorId, reason);
        }
    }

    public static class Created extends Common {
        @JsonCreator
        public Created(@JsonProperty("tenantId") Long tenantId,
                       @JsonProperty("ticketId") Long ticketId,
                       @JsonProperty("ticketNo") String ticketNo,
                       @JsonProperty("fromStatus") String fromStatus,
                       @JsonProperty("toStatus") String toStatus,
                       @JsonProperty("priority") String priority,
                       @JsonProperty("assigneeId") Long assigneeId,
                       @JsonProperty("operatorId") Long operatorId,
                       @JsonProperty("reason") String reason) {
            super(tenantId, ticketId, ticketNo, fromStatus, toStatus, priority, assigneeId, operatorId, reason);
        }
        @Override public String eventType() { return CREATED; }
    }

    public static class Assigned extends Common {
        @JsonCreator
        public Assigned(@JsonProperty("tenantId") Long tenantId,
                        @JsonProperty("ticketId") Long ticketId,
                        @JsonProperty("ticketNo") String ticketNo,
                        @JsonProperty("fromStatus") String fromStatus,
                        @JsonProperty("toStatus") String toStatus,
                        @JsonProperty("priority") String priority,
                        @JsonProperty("assigneeId") Long assigneeId,
                        @JsonProperty("operatorId") Long operatorId,
                        @JsonProperty("reason") String reason) {
            super(tenantId, ticketId, ticketNo, fromStatus, toStatus, priority, assigneeId, operatorId, reason);
        }
        @Override public String eventType() { return ASSIGNED; }
    }

    public static class Started extends Common {
        @JsonCreator
        public Started(@JsonProperty("tenantId") Long tenantId,
                       @JsonProperty("ticketId") Long ticketId,
                       @JsonProperty("ticketNo") String ticketNo,
                       @JsonProperty("fromStatus") String fromStatus,
                       @JsonProperty("toStatus") String toStatus,
                       @JsonProperty("priority") String priority,
                       @JsonProperty("assigneeId") Long assigneeId,
                       @JsonProperty("operatorId") Long operatorId,
                       @JsonProperty("reason") String reason) {
            super(tenantId, ticketId, ticketNo, fromStatus, toStatus, priority, assigneeId, operatorId, reason);
        }
        @Override public String eventType() { return STARTED; }
    }

    public static class Resolved extends Common {
        @JsonCreator
        public Resolved(@JsonProperty("tenantId") Long tenantId,
                        @JsonProperty("ticketId") Long ticketId,
                        @JsonProperty("ticketNo") String ticketNo,
                        @JsonProperty("fromStatus") String fromStatus,
                        @JsonProperty("toStatus") String toStatus,
                        @JsonProperty("priority") String priority,
                        @JsonProperty("assigneeId") Long assigneeId,
                        @JsonProperty("operatorId") Long operatorId,
                        @JsonProperty("reason") String reason) {
            super(tenantId, ticketId, ticketNo, fromStatus, toStatus, priority, assigneeId, operatorId, reason);
        }
        @Override public String eventType() { return RESOLVED; }
    }

    public static class Closed extends Common {
        @JsonCreator
        public Closed(@JsonProperty("tenantId") Long tenantId,
                      @JsonProperty("ticketId") Long ticketId,
                      @JsonProperty("ticketNo") String ticketNo,
                      @JsonProperty("fromStatus") String fromStatus,
                      @JsonProperty("toStatus") String toStatus,
                      @JsonProperty("priority") String priority,
                      @JsonProperty("assigneeId") Long assigneeId,
                      @JsonProperty("operatorId") Long operatorId,
                      @JsonProperty("reason") String reason) {
            super(tenantId, ticketId, ticketNo, fromStatus, toStatus, priority, assigneeId, operatorId, reason);
        }
        @Override public String eventType() { return CLOSED; }
    }

    public static class Cancelled extends Common {
        @JsonCreator
        public Cancelled(@JsonProperty("tenantId") Long tenantId,
                         @JsonProperty("ticketId") Long ticketId,
                         @JsonProperty("ticketNo") String ticketNo,
                         @JsonProperty("fromStatus") String fromStatus,
                         @JsonProperty("toStatus") String toStatus,
                         @JsonProperty("priority") String priority,
                         @JsonProperty("assigneeId") Long assigneeId,
                         @JsonProperty("operatorId") Long operatorId,
                         @JsonProperty("reason") String reason) {
            super(tenantId, ticketId, ticketNo, fromStatus, toStatus, priority, assigneeId, operatorId, reason);
        }
        @Override public String eventType() { return CANCELLED; }
    }

    public static class Escalated extends Common {
        @JsonCreator
        public Escalated(@JsonProperty("tenantId") Long tenantId,
                         @JsonProperty("ticketId") Long ticketId,
                         @JsonProperty("ticketNo") String ticketNo,
                         @JsonProperty("fromStatus") String fromStatus,
                         @JsonProperty("toStatus") String toStatus,
                         @JsonProperty("priority") String priority,
                         @JsonProperty("assigneeId") Long assigneeId,
                         @JsonProperty("operatorId") Long operatorId,
                         @JsonProperty("reason") String reason) {
            super(tenantId, ticketId, ticketNo, fromStatus, toStatus, priority, assigneeId, operatorId, reason);
        }
        @Override public String eventType() { return ESCALATED; }
    }

    public static class Rated extends Common {
        @JsonCreator
        public Rated(@JsonProperty("tenantId") Long tenantId,
                     @JsonProperty("ticketId") Long ticketId,
                     @JsonProperty("ticketNo") String ticketNo,
                     @JsonProperty("fromStatus") String fromStatus,
                     @JsonProperty("toStatus") String toStatus,
                     @JsonProperty("priority") String priority,
                     @JsonProperty("assigneeId") Long assigneeId,
                     @JsonProperty("operatorId") Long operatorId,
                     @JsonProperty("reason") String reason) {
            super(tenantId, ticketId, ticketNo, fromStatus, toStatus, priority, assigneeId, operatorId, reason);
        }
        @Override public String eventType() { return RATED; }
    }
}
