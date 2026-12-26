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
    // 需求预测建议（4.47）
    public static final String PU_DEMAND_SUGGESTED = "pu.demandSuggested";
    // 质量扣款（4.50）
    public static final String PU_QUALITY_CLAIM_CREATED = "pu.qualityClaimCreated";
    public static final String PU_QUALITY_CLAIM_SUBMITTED = "pu.qualityClaimSubmitted";
    public static final String PU_QUALITY_CLAIM_APPROVED = "pu.qualityClaimApproved";
    public static final String PU_QUALITY_CLAIM_REJECTED = "pu.qualityClaimRejected";
    public static final String PU_QUALITY_CLAIM_SETTLED = "pu.qualityClaimSettled";
    // 合同电子签与版本化（4.51）
    public static final String PU_CONTRACT_VERSION_CREATED = "pu.contractVersionCreated";
    public static final String PU_CONTRACT_VERSION_SUBMITTED = "pu.contractVersionSubmitted";
    public static final String PU_CONTRACT_SIGNED = "pu.contractSigned";
    public static final String PU_CONTRACT_VERSION_ACTIVATED = "pu.contractVersionActivated";
    // 采购询比价与多轮报价（4.52）
    public static final String PU_RFQ_CREATED = "pu.rfqCreated";
    public static final String PU_RFQ_OPENED = "pu.rfqOpened";
    public static final String PU_RFQ_ROUND_CLOSED = "pu.rfqRoundClosed";
    public static final String PU_RFQ_QUOTE_SUBMITTED = "pu.rfqQuoteSubmitted";
    public static final String PU_RFQ_QUOTE_WITHDRAWN = "pu.rfqQuoteWithdrawn";
    public static final String PU_RFQ_AWARDED = "pu.rfqAwarded";
    public static final String PU_RFQ_CANCELLED = "pu.rfqCancelled";
    public static final String PU_RFQ_CONVERTED = "pu.rfqConverted";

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
            case PU_DEMAND_SUGGESTED -> throw new ProcurementException(ProcurementErrorCode.PARAM_INVALID,
                    "pu.demandSuggested 请用 DemandSuggested 构造器（携带建议明细）");
            case PU_QUALITY_CLAIM_CREATED -> new QualityClaimCreated(tenantId, aggregateId, type, status, amount, reason);
            case PU_QUALITY_CLAIM_SUBMITTED -> new QualityClaimSubmitted(tenantId, aggregateId, type, status, amount, reason);
            case PU_QUALITY_CLAIM_APPROVED -> new QualityClaimApproved(tenantId, aggregateId, type, status, amount, reason);
            case PU_QUALITY_CLAIM_REJECTED -> new QualityClaimRejected(tenantId, aggregateId, type, status, amount, reason);
            case PU_QUALITY_CLAIM_SETTLED -> new QualityClaimSettled(tenantId, aggregateId, type, status, amount, reason);
            case PU_CONTRACT_VERSION_CREATED -> new ContractVersionCreated(tenantId, aggregateId, type, status, amount, reason);
            case PU_CONTRACT_VERSION_SUBMITTED -> new ContractVersionSubmitted(tenantId, aggregateId, type, status, amount, reason);
            case PU_CONTRACT_SIGNED -> new ContractSigned(tenantId, aggregateId, type, status, amount, reason);
            case PU_CONTRACT_VERSION_ACTIVATED -> new ContractVersionActivated(tenantId, aggregateId, type, status, amount, reason);
            case PU_RFQ_CREATED -> new RfqCreated(tenantId, aggregateId, type, status, amount, reason);
            case PU_RFQ_OPENED -> new RfqOpened(tenantId, aggregateId, type, status, amount, reason);
            case PU_RFQ_ROUND_CLOSED -> new RfqRoundClosed(tenantId, aggregateId, type, status, amount, reason);
            case PU_RFQ_QUOTE_SUBMITTED -> new RfqQuoteSubmitted(tenantId, aggregateId, type, status, amount, reason);
            case PU_RFQ_QUOTE_WITHDRAWN -> new RfqQuoteWithdrawn(tenantId, aggregateId, type, status, amount, reason);
            case PU_RFQ_AWARDED -> new RfqAwarded(tenantId, aggregateId, type, status, amount, reason);
            case PU_RFQ_CANCELLED -> new RfqCancelled(tenantId, aggregateId, type, status, amount, reason);
            case PU_RFQ_CONVERTED -> new RfqConverted(tenantId, aggregateId, type, status, amount, reason);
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
        if (PU_QUALITY_CLAIM_CREATED.equals(eventType) || PU_QUALITY_CLAIM_SUBMITTED.equals(eventType)
                || PU_QUALITY_CLAIM_APPROVED.equals(eventType) || PU_QUALITY_CLAIM_REJECTED.equals(eventType)
                || PU_QUALITY_CLAIM_SETTLED.equals(eventType)) {
            return "QUALITY_CLAIM";
        }
        if (PU_CONTRACT_VERSION_CREATED.equals(eventType) || PU_CONTRACT_VERSION_SUBMITTED.equals(eventType)
                || PU_CONTRACT_SIGNED.equals(eventType) || PU_CONTRACT_VERSION_ACTIVATED.equals(eventType)) {
            return "CONTRACT_VERSION";
        }
        if (PU_RFQ_QUOTE_SUBMITTED.equals(eventType) || PU_RFQ_QUOTE_WITHDRAWN.equals(eventType)) {
            return "RFQ_QUOTE";
        }
        if (PU_RFQ_CREATED.equals(eventType) || PU_RFQ_OPENED.equals(eventType)
                || PU_RFQ_ROUND_CLOSED.equals(eventType) || PU_RFQ_AWARDED.equals(eventType)
                || PU_RFQ_CANCELLED.equals(eventType) || PU_RFQ_CONVERTED.equals(eventType)) {
            return "RFQ";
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

    // ---------------------------- 质量扣款（4.50） ----------------------------
    public static class QualityClaimCreated extends Common {
        @JsonCreator public QualityClaimCreated(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) { super(t, a, at, s, am, r); }
        @Override public String eventType() { return PU_QUALITY_CLAIM_CREATED; }
    }
    public static class QualityClaimSubmitted extends Common {
        @JsonCreator public QualityClaimSubmitted(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) { super(t, a, at, s, am, r); }
        @Override public String eventType() { return PU_QUALITY_CLAIM_SUBMITTED; }
    }
    public static class QualityClaimApproved extends Common {
        @JsonCreator public QualityClaimApproved(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) { super(t, a, at, s, am, r); }
        @Override public String eventType() { return PU_QUALITY_CLAIM_APPROVED; }
    }
    public static class QualityClaimRejected extends Common {
        @JsonCreator public QualityClaimRejected(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) { super(t, a, at, s, am, r); }
        @Override public String eventType() { return PU_QUALITY_CLAIM_REJECTED; }
    }
    public static class QualityClaimSettled extends Common {
        @JsonCreator public QualityClaimSettled(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) { super(t, a, at, s, am, r); }
        @Override public String eventType() { return PU_QUALITY_CLAIM_SETTLED; }
    }

    // ---------------------------- 合同电子签与版本化（4.51） ----------------------------
    public static class ContractVersionCreated extends Common {
        @JsonCreator public ContractVersionCreated(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) { super(t, a, at, s, am, r); }
        @Override public String eventType() { return PU_CONTRACT_VERSION_CREATED; }
    }
    public static class ContractVersionSubmitted extends Common {
        @JsonCreator public ContractVersionSubmitted(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) { super(t, a, at, s, am, r); }
        @Override public String eventType() { return PU_CONTRACT_VERSION_SUBMITTED; }
    }
    public static class ContractSigned extends Common {
        @JsonCreator public ContractSigned(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) { super(t, a, at, s, am, r); }
        @Override public String eventType() { return PU_CONTRACT_SIGNED; }
    }
    public static class ContractVersionActivated extends Common {
        @JsonCreator public ContractVersionActivated(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) { super(t, a, at, s, am, r); }
        @Override public String eventType() { return PU_CONTRACT_VERSION_ACTIVATED; }
    }

    // ---------------------------- 询比价与多轮报价（4.52） ----------------------------
    public static class RfqCreated extends Common {
        @JsonCreator public RfqCreated(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) { super(t, a, at, s, am, r); }
        @Override public String eventType() { return PU_RFQ_CREATED; }
    }
    public static class RfqOpened extends Common {
        @JsonCreator public RfqOpened(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) { super(t, a, at, s, am, r); }
        @Override public String eventType() { return PU_RFQ_OPENED; }
    }
    public static class RfqRoundClosed extends Common {
        @JsonCreator public RfqRoundClosed(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) { super(t, a, at, s, am, r); }
        @Override public String eventType() { return PU_RFQ_ROUND_CLOSED; }
    }
    public static class RfqQuoteSubmitted extends Common {
        @JsonCreator public RfqQuoteSubmitted(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) { super(t, a, at, s, am, r); }
        @Override public String eventType() { return PU_RFQ_QUOTE_SUBMITTED; }
    }
    public static class RfqQuoteWithdrawn extends Common {
        @JsonCreator public RfqQuoteWithdrawn(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) { super(t, a, at, s, am, r); }
        @Override public String eventType() { return PU_RFQ_QUOTE_WITHDRAWN; }
    }
    public static class RfqAwarded extends Common {
        @JsonCreator public RfqAwarded(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) { super(t, a, at, s, am, r); }
        @Override public String eventType() { return PU_RFQ_AWARDED; }
    }
    public static class RfqCancelled extends Common {
        @JsonCreator public RfqCancelled(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) { super(t, a, at, s, am, r); }
        @Override public String eventType() { return PU_RFQ_CANCELLED; }
    }
    public static class RfqConverted extends Common {
        @JsonCreator public RfqConverted(@JsonProperty("tenantId") Long t, @JsonProperty("aggregateId") Long a,
                @JsonProperty("aggregateType") String at, @JsonProperty("status") String s,
                @JsonProperty("amount") BigDecimal am, @JsonProperty("reason") String r) { super(t, a, at, s, am, r); }
        @Override public String eventType() { return PU_RFQ_CONVERTED; }
    }

    /**
     * 需求预测建议（4.47）— 携带生成采购申请所需的完整明细。
     * <p>基类字段复用：{@code aggregateId} 存建议单号字符串（非数值，故覆盖 aggregateId()）；
     * {@code reason} 存建议说明。独立字段存 sku / 数量 / 单价 / 币种 / 申请人。
     */
    public static class DemandSuggested extends ProcurementEvent {
        private final String requestId;
        private final String sku;
        private final String itemName;
        private final BigDecimal qty;
        private final BigDecimal unitPrice;
        private final String currencyCode;
        private final Long requestedBy;

        @JsonCreator
        public DemandSuggested(@JsonProperty("tenantId") Long tenantId,
                               @JsonProperty("requestId") String requestId,
                               @JsonProperty("sku") String sku,
                               @JsonProperty("status") String status,
                               @JsonProperty("itemName") String itemName,
                               @JsonProperty("qty") BigDecimal qty,
                               @JsonProperty("unitPrice") BigDecimal unitPrice,
                               @JsonProperty("currencyCode") String currencyCode,
                               @JsonProperty("requestedBy") Long requestedBy) {
            super(tenantId, 0L, "PURCHASE_REQUEST", status,
                    qty == null || unitPrice == null ? null : qty.multiply(unitPrice), requestId);
            this.requestId = requestId;
            this.sku = sku;
            this.itemName = itemName;
            this.qty = qty;
            this.unitPrice = unitPrice;
            this.currencyCode = currencyCode;
            this.requestedBy = requestedBy;
        }

        @Override public String eventType() { return PU_DEMAND_SUGGESTED; }
        @Override public String aggregateId() { return requestId; }
        public String getRequestId() { return requestId; }
        public String getSku() { return sku; }
        public String getItemName() { return itemName; }
        public BigDecimal getQty() { return qty; }
        public BigDecimal getUnitPrice() { return unitPrice; }
        public String getCurrencyCode() { return currencyCode; }
        public Long getRequestedBy() { return requestedBy; }
    }
}
