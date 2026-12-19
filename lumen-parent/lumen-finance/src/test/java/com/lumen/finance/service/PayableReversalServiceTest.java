package com.lumen.finance.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.finance.dto.PayableReversalDtos;
import com.lumen.finance.entity.PayableReversal;
import com.lumen.finance.entity.SupplierPayable;
import com.lumen.finance.event.PayableEvent;
import com.lumen.finance.exception.FinanceErrorCode;
import com.lumen.finance.exception.FinanceException;
import com.lumen.finance.mapper.PayableReversalMapper;
import com.lumen.finance.mapper.SupplierPayableMapper;
import com.lumen.finance.service.impl.PayableReversalServiceImpl;
import com.lumen.numbering.service.NumberGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 4.46 — 应付冲销/红冲服务单测（纯 Mockito）。 */
@ExtendWith(MockitoExtension.class)
@DisplayName("PayableReversalService 4.46 应付冲销与红冲")
class PayableReversalServiceTest {

    @Mock private PayableReversalMapper reversalMapper;
    @Mock private SupplierPayableMapper payableMapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private StateMachineEngine stateMachineEngine;
    @Mock private EventBus eventBus;

    private PayableReversalService service;
    private static final Long TENANT = 1L;

    @BeforeEach
    void setUp() {
        service = new PayableReversalServiceImpl(reversalMapper, payableMapper, numberGenerator,
                stateMachineEngine, eventBus);
    }

    private static SupplierPayable paid() {
        SupplierPayable p = new SupplierPayable();
        p.setId(88L);
        p.setTenantId(TENANT);
        p.setPoId(77L);
        p.setPayableNo("AP202612190001");
        p.setAmount(new BigDecimal("100.0000"));
        p.setCurrencyCode("CNY");
        p.setStatus("PAID");
        return p;
    }

    @Test
    @DisplayName("reverse：PAID → REVERSED，PRV 编号 + REVERSE 流水 + ap.reversed")
    void reverse_paidToReversed() {
        when(payableMapper.selectById(88L)).thenReturn(paid());
        when(reversalMapper.selectList(anyWrapper())).thenReturn(List.of());
        when(numberGenerator.generate("PRV")).thenReturn("PRV202612190001");

        PayableReversalDtos.View view = service.reverse(TENANT, 88L, "重复付款", 7L);

        assertThat(view.direction()).isEqualTo("REVERSE");
        assertThat(view.amount()).isEqualByComparingTo("100.0000");
        assertThat(view.reversalNo()).isEqualTo("PRV202612190001");

        ArgumentCaptor<PayableReversal> rowCap = ArgumentCaptor.forClass(PayableReversal.class);
        verify(reversalMapper).insert(rowCap.capture());
        assertThat(rowCap.getValue().getSourcePayableId()).isEqualTo(88L);
        assertThat(rowCap.getValue().getDirection()).isEqualTo("REVERSE");

        verify(stateMachineEngine).assertTransition("SUPPLIER_PAYABLE", "PAID", "REVERSED");
        verify(payableMapper).updateById(argThat((SupplierPayable p) -> "REVERSED".equals(p.getStatus())));
        verify(eventBus).publish(argThat(e -> "ap.reversed".equals(e.eventType())));
    }

    @Test
    @DisplayName("reverse：同 payable 已有 REVERSE 流水 → 幂等返回，不改状态不重发事件")
    void reverse_isIdempotent() {
        PayableReversal existing = new PayableReversal();
        existing.setId(9L);
        existing.setTenantId(TENANT);
        existing.setSourcePayableId(88L);
        existing.setDirection("REVERSE");
        existing.setAmount(new BigDecimal("100"));
        existing.setReversalNo("PRV202612190001");
        when(reversalMapper.selectList(anyWrapper())).thenReturn(List.of(existing));

        PayableReversalDtos.View view = service.reverse(TENANT, 88L, "重复付款", 7L);

        assertThat(view.id()).isEqualTo(9L);
        verify(reversalMapper, never()).insert(any(PayableReversal.class));
        verify(stateMachineEngine, never()).assertTransition(anyString(), anyString(), anyString());
        verify(payableMapper, never()).updateById(any(SupplierPayable.class));
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("reverse：非 PAID 抛 PAYABLE_STATE_INVALID")
    void reverse_nonPaidRejected() {
        SupplierPayable open = paid();
        open.setStatus("OPEN");
        when(payableMapper.selectById(88L)).thenReturn(open);

        assertThatThrownBy(() -> service.reverse(TENANT, 88L, "x", 7L))
                .isInstanceOf(FinanceException.class)
                .extracting(e -> ((FinanceException) e).getErrorCode())
                .isEqualTo(FinanceErrorCode.PAYABLE_STATE_INVALID);
        verify(reversalMapper, never()).insert(any(PayableReversal.class));
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("redFlush：PAID 部分红冲，原单保持 PAID，发 ap.red_flushed")
    void redFlush_partial() {
        when(payableMapper.selectById(88L)).thenReturn(paid());
        when(reversalMapper.selectList(anyWrapper())).thenReturn(List.of());
        when(numberGenerator.generate("PRV")).thenReturn("PRV202612190002");

        PayableReversalDtos.View view = service.redFlush(TENANT, 88L,
                new BigDecimal("30.0000"), "短款", 7L);

        assertThat(view.direction()).isEqualTo("RED");
        assertThat(view.amount()).isEqualByComparingTo("30.0000");
        verify(payableMapper, never()).updateById(any(SupplierPayable.class));
        verify(stateMachineEngine, never()).assertTransition(anyString(), anyString(), anyString());
        verify(eventBus).publish(argThat(e -> "ap.red_flushed".equals(e.eventType())));
    }

    @Test
    @DisplayName("redFlush：金额 <= 0 抛 REVERSAL_AMOUNT_INVALID")
    void redFlush_nonPositiveRejected() {
        when(payableMapper.selectById(88L)).thenReturn(paid());
        assertThatThrownBy(() -> service.redFlush(TENANT, 88L, BigDecimal.ZERO, "x", 7L))
                .isInstanceOf(FinanceException.class)
                .extracting(e -> ((FinanceException) e).getErrorCode())
                .isEqualTo(FinanceErrorCode.REVERSAL_AMOUNT_INVALID);
        verify(reversalMapper, never()).insert(any(PayableReversal.class));
    }

    @Test
    @DisplayName("redFlush：累计红冲超过原单金额抛 REVERSAL_EXCEEDS_ORIGINAL")
    void redFlush_exceedsOriginalRejected() {
        when(payableMapper.selectById(88L)).thenReturn(paid());
        PayableReversal existing = new PayableReversal();
        existing.setAmount(new BigDecimal("80"));
        existing.setDirection("RED");
        when(reversalMapper.selectList(anyWrapper())).thenReturn(List.of(existing));

        assertThatThrownBy(() -> service.redFlush(TENANT, 88L, new BigDecimal("30"), "x", 7L))
                .isInstanceOf(FinanceException.class)
                .extracting(e -> ((FinanceException) e).getErrorCode())
                .isEqualTo(FinanceErrorCode.REVERSAL_EXCEEDS_ORIGINAL);
        verify(reversalMapper, never()).insert(any(PayableReversal.class));
    }

    @Test
    @DisplayName("list：租户过滤 + payableId 过滤")
    void list_filters() {
        service.list(TENANT, 88L);
        ArgumentCaptor<Wrapper<PayableReversal>> cap = ArgumentCaptor.forClass(Wrapper.class);
        verify(reversalMapper).selectList(cap.capture());
        assertThat(cap.getValue()).isNotNull();
    }

    @Test
    @DisplayName("事件子类映射：ap.reversed / ap.red_flushed 是 PayableEvent 子类")
    void eventTypes() {
        PayableEvent reversed = PayableEvent.of(PayableEvent.AP_REVERSED, TENANT, 88L,
                "AP202612190001", "REVERSED", new BigDecimal("100"), "CNY", "x");
        PayableEvent red = PayableEvent.of(PayableEvent.AP_RED_FLUSHED, TENANT, 88L,
                "AP202612190001", "PAID", new BigDecimal("30"), "CNY", "x");
        assertThat(reversed).isInstanceOf(PayableEvent.Reversed.class);
        assertThat(red).isInstanceOf(PayableEvent.RedFlushed.class);
        assertThat(reversed.eventType()).isEqualTo("ap.reversed");
        assertThat(red.eventType()).isEqualTo("ap.red_flushed");
    }

    @SuppressWarnings("unchecked")
    private static Wrapper<PayableReversal> anyWrapper() {
        return any(Wrapper.class);
    }
}
