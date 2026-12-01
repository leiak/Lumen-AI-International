package com.lumen.quotation.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.lumen.extension.outbox.DomainEvent;
import lombok.Getter;

/** 询价 SLA 超时事件. */
@Getter
public class InquiryExpiredEvent extends DomainEvent {
    private final Long tenantId;
    private final Long inquiryId;
    private final Long overdueMinutes;

    @JsonCreator
    public InquiryExpiredEvent(@JsonProperty("tenantId") Long tenantId,
                               @JsonProperty("inquiryId") Long inquiryId,
                               @JsonProperty("overdueMinutes") Long overdueMinutes) {
        this.tenantId = tenantId;
        this.inquiryId = inquiryId;
        this.overdueMinutes = overdueMinutes;
    }

    @Override public String eventType() { return "inquiry.expired"; }
    @Override public String aggregateType() { return "INQUIRY"; }
    @Override public String aggregateId() { return String.valueOf(inquiryId); }
    @Override public Long tenantId() { return tenantId; }
}
