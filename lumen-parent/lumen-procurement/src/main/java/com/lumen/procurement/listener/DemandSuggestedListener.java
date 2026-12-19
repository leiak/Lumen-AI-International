package com.lumen.procurement.listener;

import com.lumen.common.tenant.TenantContext;
import com.lumen.procurement.dto.ProcurementDtos;
import com.lumen.procurement.event.ProcurementEvent;
import com.lumen.procurement.service.PurchaseRequestService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 需求预测建议 → 采购申请 listener（4.47）。
 *
 * <p>幂等由 {@link PurchaseRequestService#create} 的 requestId 唯一性兜底：
 * 同一建议重复投递不会重复建单。异常抛回 dispatcher 重试，不吞。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DemandSuggestedListener {

    private final PurchaseRequestService requestService;

    @EventListener
    public void onDemandSuggested(ProcurementEvent.DemandSuggested event) {
        Long previous = TenantContext.get();
        try {
            TenantContext.set(event.getTenantId());
            ProcurementDtos.CreateRequestRequest req = new ProcurementDtos.CreateRequestRequest(
                    event.getRequestId(),
                    event.getRequestedBy(),
                    "MATERIAL",
                    event.getAmount(),
                    event.getCurrencyCode(),
                    "需求预测建议: " + event.getRequestId(),
                    List.of(new ProcurementDtos.RequestItemRequest(
                            event.getSku(), event.getItemName(), event.getQty(),
                            event.getUnitPrice(), "EA")));
            requestService.create(event.getTenantId(), req);
            log.info("demandSuggested: 采购申请已就位 tenant={} requestId={} sku={}",
                    event.getTenantId(), event.getRequestId(), event.getSku());
        } finally {
            if (previous == null) {
                TenantContext.clear();
            } else {
                TenantContext.set(previous);
            }
        }
    }
}
