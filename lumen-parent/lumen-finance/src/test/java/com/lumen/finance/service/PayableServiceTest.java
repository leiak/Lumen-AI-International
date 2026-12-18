package com.lumen.finance.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.finance.dto.PayableDtos;
import com.lumen.finance.entity.SupplierPayable;
import com.lumen.finance.event.PayableEvent;
import com.lumen.finance.exception.FinanceErrorCode;
import com.lumen.finance.exception.FinanceException;
import com.lumen.finance.mapper.SupplierPayableMapper;
import com.lumen.finance.service.impl.PayableServiceImpl;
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

/**
 * 4.43 — 供应商应付域服务单测（纯 Mockito，不启 Spring）。
 *
 * <p>锁：createFromPurchase 幂等/校验/事件、approve/pay/cancel 的前置态与状态机断言/事件、
 * get 租户隔离、list 过滤。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("PayableService 4.43 供应商应付域")
class PayableServiceTest {

    @Mock private SupplierPayableMapper mapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private StateMachineEngine stateMachineEngine;
    @Mock private EventBus eventBus;

    private PayableService service;

    private static final Long TENANT = 1L;

    @BeforeEach
    void setUp() {
        service = new PayableServiceImpl(mapper, numberGenerator, stateMachineEngine, eventBus);
    }

    @Test
    @DisplayName("createFromPurchase：AP 编号 + OPEN + 发 ap.created 事件")
    void createFromPurchase_createsOpenAndPublishes() {
        when(mapper.selectOne(anyWrapper())).thenReturn(null);
        when(numberGenerator.generate("AP")).thenReturn("AP202612180001");
        when(mapper.insert(any(SupplierPayable.class))).thenAnswer(inv -> {
            SupplierPayable p = inv.getArgument(0);
            p.setId(501L);
            return 1;
        });

        PayableDtos.View view = service.createFromPurchase(TENANT, 77L, 9L,
                new BigDecimal("100.0000"), "CNY");

        assertThat(view.id()).isEqualTo(501L);
        assertThat(view.payableNo()).isEqualTo("AP202612180001");
        assertThat(view.poId()).isEqualTo(77L);
        assertThat(view.supplierId()).isEqualTo(9L);
        assertThat(view.status()).isEqualTo("OPEN");
        assertThat(view.amount()).isEqualByComparingTo("100");
        assertThat(view.currencyCode()).isEqualTo("CNY");
        assertThat(view.approvedAt()).isNull();
        assertThat(view.paidAt()).isNull();

        ArgumentCaptor<SupplierPayable> rowCap = ArgumentCaptor.forClass(SupplierPayable.class);
        verify(mapper).insert(rowCap.capture());
        assertThat(rowCap.getValue().getTenantId()).isEqualTo(TENANT);
        assertThat(rowCap.getValue().getStatus()).isEqualTo("OPEN");

        ArgumentCaptor<DomainEvent> evCap = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus).publish(evCap.capture());
        DomainEvent ev = evCap.getValue();
        assertThat(ev).isInstanceOf(PayableEvent.class);
        assertThat(ev.eventType()).isEqualTo("ap.created");
        assertThat(ev.aggregateType()).isEqualTo("SUPPLIER_PAYABLE");
        assertThat(ev.aggregateId()).isEqualTo("501");
    }

    @Test
    @DisplayName("createFromPurchase：同一 (tenant, poId) 幂等，不重插不发事件")
    void createFromPurchase_isIdempotentByPo() {
        SupplierPayable existing = row(88L, TENANT, "OPEN");
        when(mapper.selectOne(anyWrapper())).thenReturn(existing);

        PayableDtos.View view = service.createFromPurchase(TENANT, 77L, 9L,
                new BigDecimal("100"), "CNY");

        assertThat(view.id()).isEqualTo(88L);
        assertThat(view.status()).isEqualTo("OPEN");
        verify(numberGenerator, never()).generate(anyString());
        verify(mapper, never()).insert(any(SupplierPayable.class));
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("createFromPurchase：金额为负抛 PAYABLE_AMOUNT_INVALID")
    void createFromPurchase_negativeAmountRejected() {
        assertThatThrownBy(() -> service.createFromPurchase(TENANT, 77L, 9L,
                new BigDecimal("-0.01"), "CNY"))
                .isInstanceOf(FinanceException.class)
                .extracting(e -> ((FinanceException) e).getErrorCode())
                .isEqualTo(FinanceErrorCode.PAYABLE_AMOUNT_INVALID);
        verify(mapper, never()).insert(any(SupplierPayable.class));
    }

    @Test
    @DisplayName("approve：OPEN → APPROVED，写 approvedAt，发 ap.approved")
    void approve_openToApproved() {
        SupplierPayable p = row(88L, TENANT, "OPEN");
        when(mapper.selectById(88L)).thenReturn(p);
        when(mapper.updateById(any(SupplierPayable.class))).thenReturn(1);

        PayableDtos.View view = service.approve(TENANT, 88L, 7L);

        assertThat(view.status()).isEqualTo("APPROVED");
        assertThat(view.approvedAt()).isNotNull();
        verify(stateMachineEngine).assertTransition("SUPPLIER_PAYABLE", "OPEN", "APPROVED");
        verify(eventBus).publish(argThat(e -> "ap.approved".equals(e.eventType())));
    }

    @Test
    @DisplayName("approve：非 OPEN 抛 PAYABLE_STATE_INVALID 且不调状态机")
    void approve_nonOpenRejected() {
        when(mapper.selectById(88L)).thenReturn(row(88L, TENANT, "PAID"));

        assertThatThrownBy(() -> service.approve(TENANT, 88L, 7L))
                .isInstanceOf(FinanceException.class)
                .extracting(e -> ((FinanceException) e).getErrorCode())
                .isEqualTo(FinanceErrorCode.PAYABLE_STATE_INVALID);
        verify(stateMachineEngine, never()).assertTransition(anyString(), anyString(), anyString());
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("pay：APPROVED → PAID，写 paidAt，发 ap.paid")
    void pay_approvedToPaid() {
        SupplierPayable p = row(88L, TENANT, "APPROVED");
        when(mapper.selectById(88L)).thenReturn(p);
        when(mapper.updateById(any(SupplierPayable.class))).thenReturn(1);

        PayableDtos.View view = service.pay(TENANT, 88L, 7L);

        assertThat(view.status()).isEqualTo("PAID");
        assertThat(view.paidAt()).isNotNull();
        verify(stateMachineEngine).assertTransition("SUPPLIER_PAYABLE", "APPROVED", "PAID");
        verify(eventBus).publish(argThat(e -> "ap.paid".equals(e.eventType())));
    }

    @Test
    @DisplayName("pay：非 APPROVED 抛 PAYABLE_STATE_INVALID")
    void pay_nonApprovedRejected() {
        when(mapper.selectById(88L)).thenReturn(row(88L, TENANT, "OPEN"));

        assertThatThrownBy(() -> service.pay(TENANT, 88L, 7L))
                .isInstanceOf(FinanceException.class)
                .extracting(e -> ((FinanceException) e).getErrorCode())
                .isEqualTo(FinanceErrorCode.PAYABLE_STATE_INVALID);
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("cancel：OPEN → CANCELLED，记原因，发 ap.cancelled")
    void cancel_open() {
        SupplierPayable p = row(88L, TENANT, "OPEN");
        when(mapper.selectById(88L)).thenReturn(p);
        when(mapper.updateById(any(SupplierPayable.class))).thenReturn(1);

        PayableDtos.View view = service.cancel(TENANT, 88L, "供应商取消订单", 7L);

        assertThat(view.status()).isEqualTo("CANCELLED");
        assertThat(view.cancelReason()).isEqualTo("供应商取消订单");
        verify(stateMachineEngine).assertTransition("SUPPLIER_PAYABLE", "OPEN", "CANCELLED");
        verify(eventBus).publish(argThat(e -> "ap.cancelled".equals(e.eventType())));
    }

    @Test
    @DisplayName("cancel：APPROVED → CANCELLED 允许；PAID 终态拒绝")
    void cancel_approvedAllowed_paidRejected() {
        SupplierPayable approved = row(88L, TENANT, "APPROVED");
        when(mapper.selectById(88L)).thenReturn(approved);
        when(mapper.updateById(any(SupplierPayable.class))).thenReturn(1);
        assertThat(service.cancel(TENANT, 88L, "重复付款", 7L).status()).isEqualTo("CANCELLED");
        verify(stateMachineEngine).assertTransition("SUPPLIER_PAYABLE", "APPROVED", "CANCELLED");

        SupplierPayable paid = row(89L, TENANT, "PAID");
        when(mapper.selectById(89L)).thenReturn(paid);
        assertThatThrownBy(() -> service.cancel(TENANT, 89L, "晚了", 7L))
                .isInstanceOf(FinanceException.class)
                .extracting(e -> ((FinanceException) e).getErrorCode())
                .isEqualTo(FinanceErrorCode.PAYABLE_STATE_INVALID);
    }

    @Test
    @DisplayName("get：不存在与跨租户均抛 PAYABLE_NOT_FOUND")
    void get_missingOrCrossTenantRejected() {
        when(mapper.selectById(404L)).thenReturn(null);
        assertThatThrownBy(() -> service.get(TENANT, 404L))
                .isInstanceOf(FinanceException.class)
                .extracting(e -> ((FinanceException) e).getErrorCode())
                .isEqualTo(FinanceErrorCode.PAYABLE_NOT_FOUND);

        when(mapper.selectById(88L)).thenReturn(row(88L, 2L, "OPEN"));
        assertThatThrownBy(() -> service.get(TENANT, 88L))
                .isInstanceOf(FinanceException.class)
                .extracting(e -> ((FinanceException) e).getErrorCode())
                .isEqualTo(FinanceErrorCode.PAYABLE_NOT_FOUND);
    }

    @Test
    @DisplayName("list：status/supplierId 过滤透传并映射视图")
    @SuppressWarnings("unchecked")
    void list_filters() {
        when(mapper.selectList(any(Wrapper.class))).thenReturn(List.of(
                row(88L, TENANT, "OPEN"), row(89L, TENANT, "APPROVED")));

        List<PayableDtos.View> list = service.list(TENANT, "OPEN", 9L);

        assertThat(list).hasSize(2);
        assertThat(list.get(0).payableNo()).isEqualTo("AP-001");
        verify(mapper).selectList(any(Wrapper.class));
    }

    private static SupplierPayable row(Long id, Long tenantId, String status) {
        SupplierPayable p = new SupplierPayable();
        p.setId(id);
        p.setTenantId(tenantId);
        p.setPoId(77L);
        p.setSupplierId(9L);
        p.setPayableNo("AP-001");
        p.setAmount(new BigDecimal("100.0000"));
        p.setCurrencyCode("CNY");
        p.setStatus(status);
        return p;
    }

    @SuppressWarnings("unchecked")
    private static Wrapper<SupplierPayable> anyWrapper() {
        return any(Wrapper.class);
    }
}
