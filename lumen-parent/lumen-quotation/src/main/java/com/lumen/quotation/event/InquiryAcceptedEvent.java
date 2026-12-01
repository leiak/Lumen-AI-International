package com.lumen.quotation.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.lumen.extension.outbox.DomainEvent;
import lombok.Getter;

/** 销售接受询价事件. */
@Getter
public class InquiryAcceptedEvent extends DomainEvent {
    private final Long tenantId;
    private final Long inquiryId;
    private final Long salesId;

    @JsonCreator
    public InquiryAcceptedEvent(@JsonProperty("tenantId") Long tenantId,
                                @JsonProperty("inquiryId") Long inquiryId,
                                @JsonProperty("salesId") Long salesId) {
        this.tenantId = tenantId;
        this.inquiryId = inquiryId;
        this.salesId = salesId;
    }

    @Override public String eventType() { return "inquiry.accepted"; }
    @Override public String aggregateType() { return "INQUIRY"; }
    @Override public String aggregateId() { return String.valueOf(inquiryId); }
    @Override public Long tenantId() { return tenantId; }
}
