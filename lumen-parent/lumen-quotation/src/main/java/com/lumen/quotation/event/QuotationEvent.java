package com.lumen.quotation.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.lumen.extension.outbox.DomainEvent;
import lombok.Getter;

/**
 * 报价域事件：一个事件类承载 8 个 eventType（action 字段区分语义）。
 *
 * <p>与订单切片的 {@code OrderStateChangedEvent} 同款做法：DomainEvent.eventType() 是单值契约，
 * 拆成 8 个子类会放大代码面并让 registrar 多 8 处登记点。本类把这 8 个字符串全部注册，
 * listener 用 {@link #getEventType()} 判定语义。
 */
@Getter
public class QuotationEvent extends DomainEvent {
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
    private final String eventType;
    private final String reason;

    @JsonCreator
    public QuotationEvent(@JsonProperty("tenantId") Long tenantId,
                          @JsonProperty("quotationId") Long quotationId,
                          @JsonProperty("inquiryId") Long inquiryId,
                          @JsonProperty("customerId") Long customerId,
                          @JsonProperty("eventType") String eventType,
                          @JsonProperty("reason") String reason) {
        this.tenantId = tenantId;
        this.quotationId = quotationId;
        this.inquiryId = inquiryId;
        this.customerId = customerId;
        this.eventType = eventType;
        this.reason = reason;
    }

    @Override public String eventType() { return eventType; }
    @Override public String aggregateType() { return "QUOTATION"; }
    @Override public String aggregateId() { return String.valueOf(quotationId); }
    @Override public Long tenantId() { return tenantId; }
}
