package com.lumen.procurement.event;

import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.DomainEventTypeRegistrar;
import org.springframework.stereotype.Component;

import java.util.Map;

/** 采购供应域事件注册：29 个 pu/po 事件键逐键一个子类. */
@Component
public class ProcurementEventTypeRegistrar implements DomainEventTypeRegistrar {

    @Override
    public Map<String, Class<? extends DomainEvent>> registeredTypes() {
        return Map.ofEntries(
                Map.entry(ProcurementEvent.PU_REQUESTED, ProcurementEvent.Requested.class),
                Map.entry(ProcurementEvent.PU_APPROVED, ProcurementEvent.Approved.class),
                Map.entry(ProcurementEvent.PU_REJECTED, ProcurementEvent.Rejected.class),
                Map.entry(ProcurementEvent.PU_CONVERTED, ProcurementEvent.Converted.class),
                Map.entry(ProcurementEvent.PO_CREATED, ProcurementEvent.OrderCreated.class),
                Map.entry(ProcurementEvent.PO_SUBMITTED, ProcurementEvent.OrderSubmitted.class),
                Map.entry(ProcurementEvent.PO_CONFIRMED, ProcurementEvent.OrderConfirmed.class),
                Map.entry(ProcurementEvent.PO_CANCELLED, ProcurementEvent.OrderCancelled.class),
                Map.entry(ProcurementEvent.PO_PARTIAL, ProcurementEvent.OrderPartial.class),
                Map.entry(ProcurementEvent.PO_RECEIVED, ProcurementEvent.OrderReceived.class),
                Map.entry(ProcurementEvent.PO_CLOSED, ProcurementEvent.OrderClosed.class),
                Map.entry(ProcurementEvent.PU_DEMAND_SUGGESTED, ProcurementEvent.DemandSuggested.class),
                Map.entry(ProcurementEvent.PU_QUALITY_CLAIM_CREATED, ProcurementEvent.QualityClaimCreated.class),
                Map.entry(ProcurementEvent.PU_QUALITY_CLAIM_SUBMITTED, ProcurementEvent.QualityClaimSubmitted.class),
                Map.entry(ProcurementEvent.PU_QUALITY_CLAIM_APPROVED, ProcurementEvent.QualityClaimApproved.class),
                Map.entry(ProcurementEvent.PU_QUALITY_CLAIM_REJECTED, ProcurementEvent.QualityClaimRejected.class),
                Map.entry(ProcurementEvent.PU_QUALITY_CLAIM_SETTLED, ProcurementEvent.QualityClaimSettled.class),
                Map.entry(ProcurementEvent.PU_CONTRACT_VERSION_CREATED, ProcurementEvent.ContractVersionCreated.class),
                Map.entry(ProcurementEvent.PU_CONTRACT_VERSION_SUBMITTED, ProcurementEvent.ContractVersionSubmitted.class),
                Map.entry(ProcurementEvent.PU_CONTRACT_SIGNED, ProcurementEvent.ContractSigned.class),
                Map.entry(ProcurementEvent.PU_CONTRACT_VERSION_ACTIVATED, ProcurementEvent.ContractVersionActivated.class),
                Map.entry(ProcurementEvent.PU_RFQ_CREATED, ProcurementEvent.RfqCreated.class),
                Map.entry(ProcurementEvent.PU_RFQ_OPENED, ProcurementEvent.RfqOpened.class),
                Map.entry(ProcurementEvent.PU_RFQ_ROUND_CLOSED, ProcurementEvent.RfqRoundClosed.class),
                Map.entry(ProcurementEvent.PU_RFQ_QUOTE_SUBMITTED, ProcurementEvent.RfqQuoteSubmitted.class),
                Map.entry(ProcurementEvent.PU_RFQ_QUOTE_WITHDRAWN, ProcurementEvent.RfqQuoteWithdrawn.class),
                Map.entry(ProcurementEvent.PU_RFQ_AWARDED, ProcurementEvent.RfqAwarded.class),
                Map.entry(ProcurementEvent.PU_RFQ_CANCELLED, ProcurementEvent.RfqCancelled.class),
                Map.entry(ProcurementEvent.PU_RFQ_CONVERTED, ProcurementEvent.RfqConverted.class)
        );
    }
}
