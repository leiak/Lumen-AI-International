package com.lumen.procurement.service;

import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.finance.dto.PayableDtos;
import com.lumen.finance.dto.PayableReversalDtos;
import com.lumen.finance.exception.FinanceException;
import com.lumen.finance.service.PayableReversalService;
import com.lumen.finance.service.PayableService;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.procurement.ProcurementErrorCode;
import com.lumen.procurement.ProcurementException;
import com.lumen.procurement.dto.QualityClaimDtos;
import com.lumen.procurement.entity.PurchaseOrder;
import com.lumen.procurement.entity.PurchaseOrderItem;
import com.lumen.procurement.entity.QualityClaim;
import com.lumen.procurement.event.ProcurementEvent;
import com.lumen.procurement.mapper.PurchaseOrderItemMapper;
import com.lumen.procurement.mapper.PurchaseOrderMapper;
import com.lumen.procurement.mapper.QualityClaimMapper;
import com.lumen.procurement.service.impl.QualityClaimServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 4.50 质量扣款服务单测：金额计算/幂等/状态机/结算联动 redFlush. */
@ExtendWith(MockitoExtension.class)
class QualityClaimServiceTest {

    private static final long TENANT = 1L;
    private static final long PO = 100L;
    private static final long PAYABLE = 500L;

    @Mock QualityClaimMapper mapper;
    @Mock PurchaseOrderMapper poMapper;
    @Mock PurchaseOrderItemMapper itemMapper;
    @Mock PayableService payableService;
    @Mock PayableReversalService reversalService;
    @Mock NumberGenerator numberGenerator;
    @Mock StateMachineEngine stateMachineEngine;
    @Mock EventBus eventBus;

    @InjectMocks QualityClaimServiceImpl service;

    @BeforeEach
    void setUp() { TenantContext.set(TENANT); }

    @AfterEach
    void tearDown() { TenantContext.clear(); }

    @Test
    @DisplayName("create：UNQUALIFIED 行按 receivedQty×unitPrice×penaltyRate 计扣款并落库发事件")
    void create_unqualifiedLine_calculatesAmount() {
        when(mapper.selectOne(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(null);
        when(poMapper.selectById(PO)).thenReturn(po(PO, 7L, "CNY"));
        when(itemMapper.selectList(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class)))
                .thenReturn(List.of(item(PO, "SKU-1", "3", "10.0000", "UNQUALIFIED")));
        when(payableService.list(TENANT, null, 7L)).thenReturn(List.of(payable()));
        when(numberGenerator.generate("QCL")).thenReturn("QCL202612230001");

        QualityClaimDtos.View view = service.create(TENANT, PO, "SKU-1", new BigDecimal("0.5000"), "质检不合格", 42L);

        assertThat(view.claimAmount()).isEqualByComparingTo("15.0000");
        assertThat(view.status()).isEqualTo("DRAFT");
        assertThat(view.payableId()).isEqualTo(PAYABLE);
        verify(mapper).insert(any(QualityClaim.class));
        ArgumentCaptor<ProcurementEvent> cap = ArgumentCaptor.forClass(ProcurementEvent.class);
        verify(eventBus).publish(cap.capture());
        assertThat(cap.getValue().eventType()).isEqualTo(ProcurementEvent.PU_QUALITY_CLAIM_CREATED);
    }

    @Test
    @DisplayName("create：已存在 (poId, sku) 时幂等返回")
    void create_duplicate_returnsExisting() {
        QualityClaim existing = claim(88L, "DRAFT");
        when(mapper.selectOne(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(existing);

        QualityClaimDtos.View view = service.create(TENANT, PO, "SKU-1", BigDecimal.ONE, "重复", 42L);

        assertThat(view.id()).isEqualTo(88L);
        verify(mapper, never()).insert(any(QualityClaim.class));
    }

    @Test
    @DisplayName("create：QUALIFIED 行不可发起扣款")
    void create_qualifiedLine_rejected() {
        when(mapper.selectOne(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(null);
        when(poMapper.selectById(PO)).thenReturn(po(PO, 7L, "CNY"));
        when(itemMapper.selectList(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class)))
                .thenReturn(List.of(item(PO, "SKU-1", "3", "10.0000", "QUALIFIED")));

        assertThatThrownBy(() -> service.create(TENANT, PO, "SKU-1", BigDecimal.ONE, "无差异", 42L))
                .isInstanceOf(ProcurementException.class)
                .extracting(e -> ((ProcurementException) e).getErrorCode())
                .isEqualTo(ProcurementErrorCode.QUALITY_CLAIM_NOT_ELIGIBLE);
    }

    @Test
    @DisplayName("create：penaltyRate 越界拒绝")
    void create_badPenaltyRate_rejected() {
        assertThatThrownBy(() -> service.create(TENANT, PO, "SKU-1", new BigDecimal("1.5"), "越界", 42L))
                .isInstanceOf(ProcurementException.class)
                .extracting(e -> ((ProcurementException) e).getErrorCode())
                .isEqualTo(ProcurementErrorCode.QUALITY_CLAIM_PENALTY_INVALID);
    }

    @Test
    @DisplayName("submit / approve / reject 按状态机推进并发事件")
    void lifecycle_transitions() {
        QualityClaim draft = claim(88L, "DRAFT");
        when(mapper.selectById(88L)).thenReturn(draft);
        service.submit(TENANT, 88L, 42L);
        assertThat(draft.getStatus()).isEqualTo("SUBMITTED");
        assertThat(draft.getSubmittedAt()).isNotNull();

        service.approve(TENANT, 88L, 42L);
        assertThat(draft.getStatus()).isEqualTo("APPROVED");

        service.reject(TENANT, 88L, "证据不足", 42L);
        assertThat(draft.getStatus()).isEqualTo("REJECTED");
        assertThat(draft.getRejectReason()).isEqualTo("证据不足");

        ArgumentCaptor<ProcurementEvent> cap = ArgumentCaptor.forClass(ProcurementEvent.class);
        verify(eventBus, org.mockito.Mockito.times(3)).publish(cap.capture());
        assertThat(cap.getAllValues()).extracting(ProcurementEvent::eventType).containsExactly(
                ProcurementEvent.PU_QUALITY_CLAIM_SUBMITTED,
                ProcurementEvent.PU_QUALITY_CLAIM_APPROVED,
                ProcurementEvent.PU_QUALITY_CLAIM_REJECTED);
    }

    @Test
    @DisplayName("settle：APPROVED + 应付 PAID → 调 redFlush 并转 SETTLED")
    void settle_callsRedFlush() {
        QualityClaim approved = claim(88L, "APPROVED");
        when(mapper.selectById(88L)).thenReturn(approved);
        when(payableService.get(TENANT, PAYABLE)).thenReturn(payable("PAID"));
        when(reversalService.redFlush(eq(TENANT), eq(PAYABLE), any(BigDecimal.class), any(String.class), eq(42L)))
                .thenReturn(new PayableReversalDtos.View(1L, "PRV-1", PAYABLE, "RED",
                        new BigDecimal("30.0000"), "CNY", "应付部分红冲", 42L, null));

        QualityClaimDtos.View view = service.settle(TENANT, 88L, 42L);

        assertThat(view.status()).isEqualTo("SETTLED");
        assertThat(view.settledAt()).isNotNull();
        verify(reversalService).redFlush(eq(TENANT), eq(PAYABLE), eq(new BigDecimal("30.0000")),
                eq("质量扣款 " + approved.getClaimNo()), eq(42L));
    }

    @Test
    @DisplayName("settle：应付未 PAID 时拒绝且不调 redFlush")
    void settle_unpaidPayable_rejected() {
        QualityClaim approved = claim(88L, "APPROVED");
        when(mapper.selectById(88L)).thenReturn(approved);
        when(payableService.get(TENANT, PAYABLE)).thenReturn(payable("OPEN"));

        assertThatThrownBy(() -> service.settle(TENANT, 88L, 42L))
                .isInstanceOf(FinanceException.class);
        verify(reversalService, never()).redFlush(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("状态非法操作拒绝")
    void invalidState_rejected() {
        QualityClaim draft = claim(88L, "DRAFT");
        when(mapper.selectById(88L)).thenReturn(draft);

        assertThatThrownBy(() -> service.approve(TENANT, 88L, 42L))
                .isInstanceOf(ProcurementException.class)
                .extracting(e -> ((ProcurementException) e).getErrorCode())
                .isEqualTo(ProcurementErrorCode.QUALITY_CLAIM_STATE_INVALID);
    }

    // ==================== helpers ====================

    private static PurchaseOrder po(long id, long supplierId, String currency) {
        PurchaseOrder p = new PurchaseOrder();
        p.setId(id);
        p.setTenantId(TENANT);
        p.setSupplierId(supplierId);
        p.setCurrencyCode(currency);
        p.setOrderAmount(new BigDecimal("100.0000"));
        return p;
    }

    private static PurchaseOrderItem item(long poId, String sku, String qty, String price, String quality) {
        PurchaseOrderItem i = new PurchaseOrderItem();
        i.setPoId(poId);
        i.setSku(sku);
        i.setReceivedQty(new BigDecimal(qty));
        i.setUnitPrice(new BigDecimal(price));
        i.setQualityStatus(quality);
        return i;
    }

    private static PayableDtos.View payable() { return payable("PAID"); }

    private static PayableDtos.View payable(String status) {
        return new PayableDtos.View(PAYABLE, "AP-1", PO, 7L, new BigDecimal("100.0000"),
                "CNY", status, null, null, null, null, null);
    }

    private static QualityClaim claim(long id, String status) {
        QualityClaim c = new QualityClaim();
        c.setId(id);
        c.setTenantId(TENANT);
        c.setClaimNo("QCL-1");
        c.setPoId(PO);
        c.setPayableId(PAYABLE);
        c.setSku("SKU-1");
        c.setClaimAmount(new BigDecimal("30.0000"));
        c.setStatus(status);
        return c;
    }
}
