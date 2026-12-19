package com.lumen.finance.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.finance.exception.FinanceErrorCode;
import com.lumen.finance.exception.FinanceException;
import lombok.Getter;

import java.math.BigDecimal;

/** 供应商应付域事件家族（ap.created/ap.approved/ap.paid/ap.cancelled）：一键一类，避免 outbox 注册碰撞. */
@Getter
public abstract class PayableEvent extends DomainEvent {
    public static final String AP_CREATED = "ap.created";
    public static final String AP_APPROVED = "ap.approved";
    public static final String AP_PAID = "ap.paid";
    public static final String AP_CANCELLED = "ap.cancelled";
    public static final String AP_REVERSED = "ap.reversed";
    public static final String AP_RED_FLUSHED = "ap.red_flushed";

    private final Long tenantId;
    private final Long payableId;
    private final String payableNo;
    private final String status;
    private final BigDecimal amount;
    private final String currencyCode;
    private final String reason;

    protected PayableEvent(Long tenantId, Long payableId, String payableNo, String status,
                           BigDecimal amount, String currencyCode, String reason) {
        this.tenantId = tenantId;
        this.payableId = payableId;
        this.payableNo = payableNo;
        this.status = status;
        this.amount = amount;
        this.currencyCode = currencyCode;
        this.reason = reason;
    }

    @Override public String aggregateType() { return "SUPPLIER_PAYABLE"; }
    @Override public String aggregateId() { return String.valueOf(payableId); }
    @Override public Long tenantId() { return tenantId; }

    public static PayableEvent of(String eventType, Long tenantId, Long payableId, String payableNo,
                                  String status, BigDecimal amount, String currencyCode, String reason) {
        return switch (eventType) {
            case AP_CREATED -> new Created(tenantId, payableId, payableNo, status, amount, currencyCode, reason);
            case AP_APPROVED -> new Approved(tenantId, payableId, payableNo, status, amount, currencyCode, reason);
            case AP_PAID -> new Paid(tenantId, payableId, payableNo, status, amount, currencyCode, reason);
            case AP_CANCELLED -> new Cancelled(tenantId, payableId, payableNo, status, amount, currencyCode, reason);
            case AP_REVERSED -> new Reversed(tenantId, payableId, payableNo, status, amount, currencyCode, reason);
            case AP_RED_FLUSHED -> new RedFlushed(tenantId, payableId, payableNo, status, amount, currencyCode, reason);
            default -> throw new FinanceException(FinanceErrorCode.PAYABLE_STATE_INVALID,
                    "未知应付事件类型: " + eventType);
        };
    }

    public static class Created extends PayableEvent {
        @JsonCreator
        public Created(@JsonProperty("tenantId") Long tenantId, @JsonProperty("payableId") Long payableId,
                       @JsonProperty("payableNo") String payableNo, @JsonProperty("status") String status,
                       @JsonProperty("amount") BigDecimal amount, @JsonProperty("currencyCode") String currencyCode,
                       @JsonProperty("reason") String reason) {
            super(tenantId, payableId, payableNo, status, amount, currencyCode, reason);
        }
        @Override public String eventType() { return AP_CREATED; }
    }

    public static class Approved extends PayableEvent {
        @JsonCreator
        public Approved(@JsonProperty("tenantId") Long tenantId, @JsonProperty("payableId") Long payableId,
                        @JsonProperty("payableNo") String payableNo, @JsonProperty("status") String status,
                        @JsonProperty("amount") BigDecimal amount, @JsonProperty("currencyCode") String currencyCode,
                        @JsonProperty("reason") String reason) {
            super(tenantId, payableId, payableNo, status, amount, currencyCode, reason);
        }
        @Override public String eventType() { return AP_APPROVED; }
    }

    public static class Paid extends PayableEvent {
        @JsonCreator
        public Paid(@JsonProperty("tenantId") Long tenantId, @JsonProperty("payableId") Long payableId,
                    @JsonProperty("payableNo") String payableNo, @JsonProperty("status") String status,
                    @JsonProperty("amount") BigDecimal amount, @JsonProperty("currencyCode") String currencyCode,
                    @JsonProperty("reason") String reason) {
            super(tenantId, payableId, payableNo, status, amount, currencyCode, reason);
        }
        @Override public String eventType() { return AP_PAID; }
    }

    public static class Cancelled extends PayableEvent {
        @JsonCreator
        public Cancelled(@JsonProperty("tenantId") Long tenantId, @JsonProperty("payableId") Long payableId,
                         @JsonProperty("payableNo") String payableNo, @JsonProperty("status") String status,
                         @JsonProperty("amount") BigDecimal amount, @JsonProperty("currencyCode") String currencyCode,
                         @JsonProperty("reason") String reason) {
            super(tenantId, payableId, payableNo, status, amount, currencyCode, reason);
        }
        @Override public String eventType() { return AP_CANCELLED; }
    }

    /** 4.46 — 整单冲销（原单 PAID → REVERSED）。 */
    public static class Reversed extends PayableEvent {
        @JsonCreator
        public Reversed(@JsonProperty("tenantId") Long tenantId, @JsonProperty("payableId") Long payableId,
                        @JsonProperty("payableNo") String payableNo, @JsonProperty("status") String status,
                        @JsonProperty("amount") BigDecimal amount, @JsonProperty("currencyCode") String currencyCode,
                        @JsonProperty("reason") String reason) {
            super(tenantId, payableId, payableNo, status, amount, currencyCode, reason);
        }
        @Override public String eventType() { return AP_REVERSED; }
    }

    /** 4.46 — 部分红冲（原单保持 PAID）。 */
    public static class RedFlushed extends PayableEvent {
        @JsonCreator
        public RedFlushed(@JsonProperty("tenantId") Long tenantId, @JsonProperty("payableId") Long payableId,
                          @JsonProperty("payableNo") String payableNo, @JsonProperty("status") String status,
                          @JsonProperty("amount") BigDecimal amount, @JsonProperty("currencyCode") String currencyCode,
                          @JsonProperty("reason") String reason) {
            super(tenantId, payableId, payableNo, status, amount, currencyCode, reason);
        }
        @Override public String eventType() { return AP_RED_FLUSHED; }
    }
}
