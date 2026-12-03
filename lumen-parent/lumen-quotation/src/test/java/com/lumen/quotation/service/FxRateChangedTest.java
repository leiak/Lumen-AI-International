package com.lumen.quotation.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.finance.event.FxRateChangedEvent;
import com.lumen.finance.service.ExchangeRateService;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.quotation.entity.Quotation;
import com.lumen.quotation.listener.FxRateChangedListener;
import com.lumen.quotation.mapper.BaseRateMapper;
import com.lumen.quotation.mapper.InquiryMapper;
import com.lumen.quotation.mapper.QuotationItemMapper;
import com.lumen.quotation.mapper.QuotationMapper;
import com.lumen.quotation.mapper.SurchargeMapper;
import com.lumen.quotation.service.impl.QuotationServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("fx.rateChanged 未锁定报价重算")
class FxRateChangedTest {

    private final QuotationMapper mapper = mock(QuotationMapper.class);
    private final ExchangeRateService rateService = mock(ExchangeRateService.class);
    private final QuotationService service = new QuotationServiceImpl(
        mapper, mock(QuotationItemMapper.class), mock(BaseRateMapper.class),
        mock(SurchargeMapper.class), mock(InquiryMapper.class), mock(NumberGenerator.class),
        mock(QuotePipeline.class), mock(StateMachineEngine.class), mock(EventBus.class),
        rateService, mock(CustomerCreditService.class), mock(QuotationExpiryWriter.class),
        new BigDecimal("0.08"));

    @AfterEach
    void clean() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("只重算未锁定报价：按新旧汇率比例缩放金额并写 quote_fx_rate")
    void recalculatesOnlyUnlockedQuotations() {
        when(rateService.getRate("USD", "CNY", LocalDate.now())).thenReturn(new BigDecimal("8.000000"));
        when(mapper.selectList(any())).thenReturn(List.of(
            quotation(1L, "DRAFT", "4.000000"),
            quotation(2L, "SENT", "4.000000")));
        when(mapper.update(any(Quotation.class), any(Wrapper.class))).thenReturn(1);

        int changed = service.recalculateByCurrency("USD", "CNY");

        assertThat(changed).isEqualTo(1);
        org.mockito.ArgumentCaptor<Quotation> captor = org.mockito.ArgumentCaptor.forClass(Quotation.class);
        verify(mapper).update(captor.capture(), any(Wrapper.class));
        assertThat(captor.getValue().getTotalAmount()).isEqualByComparingTo("200.00");
        assertThat(captor.getValue().getQuoteFxRate()).isEqualByComparingTo("8.000000");
    }

    @Test
    @DisplayName("TenantContext 借了要还")
    void restoresTenantContext() {
        TenantContext.set(99L);
        when(rateService.getRate("USD", "CNY", LocalDate.now())).thenReturn(new BigDecimal("8"));
        when(mapper.selectList(any())).thenReturn(List.of());

        service.recalculateByCurrency("USD", "CNY");

        assertThat(TenantContext.get()).isEqualTo(99L);
    }

    @Test
    @DisplayName("listener 把事件转成对报价服务的重算调用")
    void listenerDelegatesToService() {
        QuotationService mocked = mock(QuotationService.class);

        new FxRateChangedListener(mocked).onRateChanged(
            new FxRateChangedEvent(0L, "USD", "CNY", new BigDecimal("8"), LocalDate.now()));

        verify(mocked).recalculateByCurrency("USD", "CNY");
    }

    private static Quotation quotation(long id, String status, String oldRate) {
        Quotation q = new Quotation();
        q.setId(id);
        q.setTenantId(1L);
        q.setQuotationStatus(status);
        q.setFxFrom("USD");
        q.setFxTo("CNY");
        q.setQuoteFxRate(new BigDecimal(oldRate));
        q.setSubtotalAmount(new BigDecimal("100"));
        q.setDiscountAmount(BigDecimal.ZERO);
        q.setTotalAmount(new BigDecimal("100"));
        q.setCostTotal(new BigDecimal("80"));
        q.setGrossProfit(new BigDecimal("20"));
        return q;
    }
}
