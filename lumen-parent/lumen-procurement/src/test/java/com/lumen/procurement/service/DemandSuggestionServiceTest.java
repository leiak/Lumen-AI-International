package com.lumen.procurement.service;

import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.EventBus;
import com.lumen.procurement.event.ProcurementEvent;
import com.lumen.procurement.service.impl.DemandSuggestionServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;

/** 4.47 — 需求预测建议事件源服务单测。 */
@ExtendWith(MockitoExtension.class)
@DisplayName("DemandSuggestionService 4.47 需求预测建议")
class DemandSuggestionServiceTest {

    @Mock private EventBus eventBus;
    private DemandSuggestionService service;
    private static final Long TENANT = 1L;

    @BeforeEach
    void setUp() {
        service = new DemandSuggestionServiceImpl(eventBus);
    }

    @Test
    @DisplayName("suggest：发 pu.demandSuggested 事件，requestId 确定性且字段完整")
    void suggest_publishesEvent() {
        var view = service.suggest(TENANT, "SKU-47", new BigDecimal("5"), new BigDecimal("20.5"),
                "CNY", "FORECAST-20261219", 7L);

        assertThat(view.requestId()).isEqualTo("DEMAND-1-SKU-47-FORECAST-20261219");
        assertThat(view.sku()).isEqualTo("SKU-47");
        assertThat(view.qty()).isEqualByComparingTo("5");
        assertThat(view.currencyCode()).isEqualTo("CNY");

        ArgumentCaptor<DomainEvent> cap = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus).publish(cap.capture());
        assertThat(cap.getValue()).isInstanceOf(ProcurementEvent.DemandSuggested.class);
        assertThat(cap.getValue().eventType()).isEqualTo("pu.demandSuggested");
        assertThat(cap.getValue().tenantId()).isEqualTo(TENANT);
    }

    @Test
    @DisplayName("suggest：sku 为空抛 PARAM_INVALID")
    void suggest_blankSkuRejected() {
        assertThatThrownBy(() -> service.suggest(TENANT, " ", BigDecimal.ONE,
                BigDecimal.TEN, "CNY", "SRC", 7L))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    @DisplayName("suggest：qty <= 0 抛 PARAM_INVALID")
    void suggest_nonPositiveQtyRejected() {
        assertThatThrownBy(() -> service.suggest(TENANT, "SKU-47", BigDecimal.ZERO,
                BigDecimal.TEN, "CNY", "SRC", 7L))
                .isInstanceOf(RuntimeException.class);
    }
}
