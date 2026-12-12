package com.lumen.procurement.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.procurement.ProcurementErrorCode;
import com.lumen.procurement.ProcurementException;
import lombok.Getter;

import java.math.BigDecimal;

/** 采购供应域事件家族：一键一类，避免 outbox 注册表碰撞. */
@Getter
public abstract class ProcurementEvent extends DomainEvent {
    // 采购申请/转单 (5)
    public static final String PU_REQUESTED = "pu.requested";
    public static final String PU_APPROVED = "pu.approved";
    public static final String PU_REJECTED = "pu.rejected";
    public static final String PU_CONVERTED = "pu.converted";
    public static final String PO_CREATED = "po.created";
    // 采购订单 (6)
    public static final String PO_SUBMITTED = "po.submitted";
    public static final String PO_CONFIRMED = "po.confirmed";
    public static final String PO_CANCELLED = "po.cancelled";
    public static final String PO_PARTIAL = "po.partial";
    public static final String PO_RECEIVED = "po.received";
    public static final String PO_CLOSED = "po.closed";

    private final Long tenantId;
    private final Long aggregateId;
    private final String aggregateType;
    private final String status;
    private final BigDecimal amount;
    private final String reason;

    protected ProcurementEvent(Long tenantId, Long aggregateId, String aggregateType,
                               String status, BigDecimal amount, String reason) {
        this.tenantId = tenantId;
        this.aggregateId = aggregateId;
        this.aggregateType = aggregateType;
        this.status = status;
        this.amount = amount;
        this.reason = reason;
    }

    @Override public String aggregateType() { return aggregateType; }
    @Override public String aggregateId() { return String.valueOf(aggregateId); }
    @Override public Long tenantId() { return tenantId; }

    public static ProcurementEvent of(String eventType, Long tenantId, Long aggregateId,
                                      String status, BigDecimal amount, String reason) {
        String type = aggregateTypeOf(eventType);
        return switch (eventType) {
            case PU_REQUESTED -> new Requested(tenantId, aggregateId, type, status, amount, reason);
            case PU_APPROVED -> new Approved(tenantId, aggregateId, type, status, amount, reason);
            case PU_REJECTED -> new Rejected(tenantId, aggregateId, type, status, amount, reason);
            case PU_CONVERTED -> new Converted(tenantId, aggregateId, type, status, amount, reason);
            case PO_CREATED -> new OrderCreated(tenantId, aggregateId, type, status, amount, reason);
            case PO_SUBMITTED -> new OrderSubmitted(tenantId, aggregateId, type, status, amount, reason);
            case PO_CONFIRMED -> new OrderConfirmed(tenantId, aggregateId, type, status, amount, reason);
            case PO_CANCELLED -> new OrderCancelled(tenantId, aggregateId, type, status, amount, reason);
            case PO_PARTIAL -> new OrderPartial(tenantId, aggregateId, type, status, amount, reason);
            case PO_RECEIVED -> new OrderReceived(tenantId, aggregateId, type, status, amount, reason);
            case PO_CLOSED -> new OrderClosed(tenantId, aggregateId, type, status, amount, reason);
            default -> throw new ProcurementException(ProcurementErrorCode.PARAM_INVALID,
                    "未知事件类型: " + eventType);
        };
    }

    private static String aggregateTypeOf(String eventType) {
        if (PO_CREATED.equals(eventType) || PO_SUBMITTED.equals(eventType)
                || PO_CONFIRMED.equals(eventType) || PO_CANCELLED.equals(eventType)
                || PO_PARTIAL.equals(eventType) || PO_RECEIVED.equals(eventType)
                || PO_CLOSED.equals(eventType)) {
            return "PURCHASE_ORDER";
        }
        return "PURCHASE_REQUEST";
    }

    public abstract static class Common extends ProcurementEvent {
        protected Common(Long t, Long a, String at, String s, BigDecimal am, String r) {
            super(t, a, at, s, am, r);
        }
    }

    public static class Requested extends Common {
        @JsonCreator public Requested(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) {
            super(t, a, at, s, am, r);
        }
        @Override public String eventType() { return PU_REQUESTED; }
    }
    public static class Approved extends Common {
        @JsonCreator public Approved(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) {
            super(t, a, at, s, am, r);
        }
        @Override public String eventType() { return PU_APPROVED; }
    }
    public static class Rejected extends Common {
        @JsonCreator public Rejected(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) {
            super(t, a, at, s, am, r);
        }
        @Override public String eventType() { return PU_REJECTED; }
    }
    public static class Converted extends Common {
        @JsonCreator public Converted(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) {
            super(t, a, at, s, am, r);
        }
        @Override public String eventType() { return PU_CONVERTED; }
    }
    public static class OrderCreated extends Common {
        @JsonCreator public OrderCreated(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) {
            super(t, a, at, s, am, r);
        }
        @Override public String eventType() { return PO_CREATED; }
    }
    public static class OrderSubmitted extends Common {
        @JsonCreator public OrderSubmitted(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) {
            super(t, a, at, s, am, r);
        }
        @Override public String eventType() { return PO_SUBMITTED; }
    }
    public static class OrderConfirmed extends Common {
        @JsonCreator public OrderConfirmed(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) {
            super(t, a, at, s, am, r);
        }
        @Override public String eventType() { return PO_CONFIRMED; }
    }
    public static class OrderCancelled extends Common {
        @JsonCreator public OrderCancelled(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) {
            super(t, a, at, s, am, r);
        }
        @Override public String eventType() { return PO_CANCELLED; }
    }
    public static class OrderPartial extends Common {
        @JsonCreator public OrderPartial(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) {
            super(t, a, at, s, am, r);
        }
        @Override public String eventType() { return PO_PARTIAL; }
    }
    public static class OrderReceived extends Common {
        @JsonCreator public OrderReceived(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) {
            super(t, a, at, s, am, r);
        }
        @Override public String eventType() { return PO_RECEIVED; }
    }
    public static class OrderClosed extends Common {
        @JsonCreator public OrderClosed(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) {
            super(t, a, at, s, am, r);
        }
        @Override public String eventType() { return PO_CLOSED; }
    }
}
