package com.lumen.procurement.listener;

import com.lumen.procurement.dto.ProcurementDtos;
import com.lumen.procurement.event.ProcurementEvent;
import com.lumen.procurement.service.PurchaseRequestService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 4.47 — 建议事件 → 采购申请 listener 单测。 */
@ExtendWith(MockitoExtension.class)
@DisplayName("DemandSuggestedListener 4.47")
class DemandSuggestedListenerTest {

    @Mock private PurchaseRequestService requestService;

    @Test
    @DisplayName("监听事件：建 DRAFT 采购申请，requestId/reqType/items 映射正确")
    void listener_createsPurchaseRequest() {
        DemandSuggestedListener listener = new DemandSuggestedListener(requestService);
        var event = new ProcurementEvent.DemandSuggested(1L, "DEMAND-1-SKU-47-SRC", "SKU-47",
                "补货建议", "物料名称", new BigDecimal("5"), new BigDecimal("20.5"), "CNY", 7L);

        listener.onDemandSuggested(event);

        ArgumentCaptor<ProcurementDtos.CreateRequestRequest> cap =
                ArgumentCaptor.forClass(ProcurementDtos.CreateRequestRequest.class);
        verify(requestService).create(org.mockito.ArgumentMatchers.eq(1L), cap.capture());
        var req = cap.getValue();
        assertThat(req.requestId()).isEqualTo("DEMAND-1-SKU-47-SRC");
        assertThat(req.reqType()).isEqualTo("MATERIAL");
        assertThat(req.requestedBy()).isEqualTo(7L);
        assertThat(req.items()).hasSize(1);
        assertThat(req.items().get(0).sku()).isEqualTo("SKU-47");
        assertThat(req.items().get(0).qty()).isEqualByComparingTo("5");
        assertThat(req.items().get(0).unitPrice()).isEqualByComparingTo("20.5");
    }
}
