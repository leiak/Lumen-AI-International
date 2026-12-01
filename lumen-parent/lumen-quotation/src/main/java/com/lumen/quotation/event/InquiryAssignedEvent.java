package com.lumen.quotation.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.lumen.extension.outbox.DomainEvent;
import lombok.Getter;

import java.time.LocalDateTime;

/** 询价分配事件. */
@Getter
public class InquiryAssignedEvent extends DomainEvent {
    private final Long tenantId;
    private final Long inquiryId;
    private final Long salesId;
    private final LocalDateTime slaDueAt;

    @JsonCreator
    public InquiryAssignedEvent(@JsonProperty("tenantId") Long tenantId,
                                @JsonProperty("inquiryId") Long inquiryId,
                                @JsonProperty("salesId") Long salesId,
                                @JsonProperty("slaDueAt") LocalDateTime slaDueAt) {
        this.tenantId = tenantId;
        this.inquiryId = inquiryId;
        this.salesId = salesId;
        this.slaDueAt = slaDueAt;
    }

    @Override public String eventType() { return "inquiry.assigned"; }
    @Override public String aggregateType() { return "INQUIRY"; }
    @Override public String aggregateId() { return String.valueOf(inquiryId); }
    @Override public Long tenantId() { return tenantId; }
}
