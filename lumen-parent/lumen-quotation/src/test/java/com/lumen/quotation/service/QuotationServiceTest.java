package com.lumen.quotation.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.finance.exception.FinanceErrorCode;
import com.lumen.finance.exception.FinanceException;
import com.lumen.finance.service.ExchangeRateService;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.quotation.QuotationErrorCode;
import com.lumen.quotation.QuotationException;
import com.lumen.quotation.dto.QuotationDtos;
import com.lumen.quotation.entity.Inquiry;
import com.lumen.quotation.entity.Quotation;
import com.lumen.quotation.event.QuotationEvent;
import com.lumen.quotation.mapper.BaseRateMapper;
import com.lumen.quotation.mapper.InquiryMapper;
import com.lumen.quotation.mapper.QuotationItemMapper;
import com.lumen.quotation.mapper.QuotationMapper;
import com.lumen.quotation.mapper.SurchargeMapper;
import com.lumen.quotation.service.hook.DefaultAutoQuotePolicy;
import com.lumen.quotation.service.impl.QuotationServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("QuotationService")
class QuotationServiceTest {

    @Mock private QuotationMapper quotationMapper;
    @Mock private QuotationItemMapper itemMapper;
    @Mock private BaseRateMapper baseRateMapper;
    @Mock private SurchargeMapper surchargeMapper;
    @Mock private InquiryMapper inquiryMapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private StateMachineEngine stateMachineEngine;
    @Mock private EventBus eventBus;
    @Mock private ExchangeRateService exchangeRateService;
    @Mock private CustomerCreditService creditService;
    @Mock private QuotationExpiryWriter expiryWriter;

    private QuotationService service;

    @BeforeEach
    void setUp() {
        initTableInfo(Quotation.class);
        initTableInfo(com.lumen.quotation.entity.QuotationItem.class);
        QuotePipeline pipeline = new QuotePipeline(List.of(), List.of(), new DefaultAutoQuotePolicy());
        service = new QuotationServiceImpl(quotationMapper, itemMapper, baseRateMapper, surchargeMapper,
            inquiryMapper, numberGenerator, pipeline, stateMachineEngine, eventBus,
            exchangeRateService, creditService, expiryWriter, new BigDecimal("0.08"));
    }

    /** 4.60：渲染 LambdaQueryWrapper 的 SQL 片段需要先注册 MP 表元数据（同 BookingServiceTest 口径）. */
    private static void initTableInfo(Class<?> entity) {
        com.baomidou.mybatisplus.core.MybatisConfiguration configuration =
            new com.baomidou.mybatisplus.core.MybatisConfiguration();
        org.apache.ibatis.builder.MapperBuilderAssistant assistant =
            new org.apache.ibatis.builder.MapperBuilderAssistant(configuration, "");
        assistant.setCurrentNamespace(entity.getName());
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, entity);
    }

    @Test
    @DisplayName("createDraft: 从询价复制快照，生成 QT 单号并落费用项")
    void createDraft_fromInquiry_copiesSnapshot() {
        when(inquiryMapper.selectById(7L)).thenReturn(inquiry());
        when(baseRateMapper.selectList(any())).thenReturn(List.of());
        when(surchargeMapper.selectList(any())).thenReturn(List.of());
        when(numberGenerator.generate("QT")).thenReturn("QT-20261201-000001");
        doAnswer(inv -> { ((Quotation) inv.getArgument(0)).setId(500L); return 1; })
            .when(quotationMapper).insert(any(Quotation.class));

        QuotationDtos.View view = service.createDraft(1L, 42L, new QuotationDtos.CreateDraftRequest(
            7L, "测试报价", "USD", 7, BigDecimal.ZERO, List.of(
                new QuotationDtos.FeeRuleRequest("OCEAN_FREIGHT", "海运费", "BASE", "TICKET",
                    new BigDecimal("100"), new BigDecimal("80"), "USD", "PUBLIC",
                    LocalDate.of(2026, 1, 1), null))));

        ArgumentCaptor<Quotation> captor = ArgumentCaptor.forClass(Quotation.class);
        verify(quotationMapper).insert(captor.capture());
        Quotation row = captor.getValue();
        assertThat(row.getQuotationNo()).isEqualTo("QT-20261201-000001");
        assertThat(row.getInquiryId()).isEqualTo(7L);
        assertThat(row.getCustomerId()).isEqualTo(9L);
        assertThat(row.getOriginPort()).isEqualTo("SHA");
        assertThat(row.getTotalAmount()).isEqualByComparingTo("100.00");
        assertThat(row.getQuotationStatus()).isEqualTo("DRAFT");
        ArgumentCaptor<com.lumen.quotation.entity.QuotationItem> item =
            ArgumentCaptor.forClass(com.lumen.quotation.entity.QuotationItem.class);
        verify(itemMapper).insert(item.capture());
        assertThat(item.getValue().getQuotationId()).isEqualTo(500L);
        assertThat(item.getValue().getAmount()).isEqualByComparingTo("100.00");
        assertThat(view.quotationNo()).isEqualTo("QT-20261201-000001");
    }

    @Test
    @DisplayName("submit: 毛利低于护栏 ⇒ PENDING_APPROVAL + quotation.submitted")
    void submit_belowFloor_goesPendingApproval() {
        when(quotationMapper.selectById(1L)).thenReturn(quotation("DRAFT", "0.0500"));
        when(stateMachineEngine.allowedNext("QUOTATION", "DRAFT"))
            .thenReturn(List.of("PENDING_APPROVAL", "APPROVED"));
        when(quotationMapper.update(any(Quotation.class), any(Wrapper.class))).thenReturn(1);

        QuotationDtos.View view = service.submit(1L, 1L);

        assertThat(view.quotationStatus()).isEqualTo("PENDING_APPROVAL");
        assertThat(view.approvalStatus()).isEqualTo("PENDING_APPROVAL");
        ArgumentCaptor<com.lumen.extension.outbox.DomainEvent> event =
            ArgumentCaptor.forClass(com.lumen.extension.outbox.DomainEvent.class);
        verify(eventBus).publish(event.capture());
        assertThat(event.getValue().eventType()).isEqualTo(QuotationEvent.SUBMITTED);
    }

    @Test
    @DisplayName("approve: 非主管 ⇒ 403")
    void approve_requiresSupervisor() {
        assertThatThrownBy(() -> service.approve(1L, 1L, 42L, "order_sales"))
            .isInstanceOf(QuotationException.class)
            .extracting(e -> ((QuotationException) e).getErrorCode())
            .isEqualTo(QuotationErrorCode.FORBIDDEN);
        verify(quotationMapper, never()).selectById(any());
    }

    @Test
    @DisplayName("send: 唯一锁价时点 —— 写 locked_fx_rate / lock_rate_date / valid_until")
    void send_locksPriceAndFx() {
        when(quotationMapper.selectById(1L)).thenReturn(quotation("APPROVED", "0.2000"));
        when(exchangeRateService.getRate("USD", "CNY", LocalDate.of(2026, 12, 20)))
            .thenReturn(new BigDecimal("7.200000"));
        when(stateMachineEngine.allowedNext("QUOTATION", "APPROVED")).thenReturn(List.of("SENT"));
        when(quotationMapper.update(any(Quotation.class), any(Wrapper.class))).thenReturn(1);

        QuotationDtos.View view = service.send(1L, 1L);

        ArgumentCaptor<Quotation> captor = ArgumentCaptor.forClass(Quotation.class);
        verify(quotationMapper).update(captor.capture(), any(Wrapper.class));
        Quotation row = captor.getValue();
        assertThat(row.getLockedFxRate()).isEqualByComparingTo("7.200000");
        assertThat(row.getLockRateDate()).isEqualTo(LocalDate.of(2026, 12, 20));
        assertThat(row.getPriceLockedAt()).isNotNull();
        assertThat(row.getValidUntil()).isBetween(LocalDateTime.now().plusDays(7).minusMinutes(1),
                                                   LocalDateTime.now().plusDays(7).plusMinutes(1));
        assertThat(view.quotationStatus()).isEqualTo("SENT");
    }

    @Test
    @DisplayName("send: 同币种直接写 1，不查汇率表")
    void send_sameCurrency_writesRateOne() {
        Quotation row = quotation("APPROVED", "0.2000");
        row.setFxTo("USD");
        when(quotationMapper.selectById(1L)).thenReturn(row);
        when(stateMachineEngine.allowedNext("QUOTATION", "APPROVED")).thenReturn(List.of("SENT"));
        when(quotationMapper.update(any(Quotation.class), any(Wrapper.class))).thenReturn(1);

        service.send(1L, 1L);

        verify(exchangeRateService, never()).getRate(any(), any(), any());
        ArgumentCaptor<Quotation> captor = ArgumentCaptor.forClass(Quotation.class);
        verify(quotationMapper).update(captor.capture(), any(Wrapper.class));
        assertThat(captor.getValue().getLockedFxRate()).isEqualByComparingTo("1");
    }

    @Test
    @DisplayName("send: 缺汇率 ⇒ 422 且不发送")
    void send_missingRate_rejected() {
        when(quotationMapper.selectById(1L)).thenReturn(quotation("APPROVED", "0.2000"));
        when(exchangeRateService.getRate(eq("USD"), eq("CNY"), any()))
            .thenThrow(new FinanceException(FinanceErrorCode.RATE_UNAVAILABLE));

        assertThatThrownBy(() -> service.send(1L, 1L))
            .isInstanceOf(QuotationException.class)
            .extracting(e -> ((QuotationException) e).getErrorCode())
            .isEqualTo(QuotationErrorCode.FX_RATE_MISSING);
        verify(quotationMapper, never()).update(any(Quotation.class), any(Wrapper.class));
    }

    @Test
    @DisplayName("send: 授信开启时先占用额度，再锁价发送")
    void send_creditEnabled_holds() {
        Quotation q = quotation("APPROVED", "0.2000");
        q.setFxTo("USD");
        when(quotationMapper.selectById(1L)).thenReturn(q);
        when(creditService.isEnabled()).thenReturn(true);
        when(stateMachineEngine.allowedNext("QUOTATION", "APPROVED")).thenReturn(List.of("SENT"));
        when(quotationMapper.update(any(Quotation.class), any(Wrapper.class))).thenReturn(1);

        service.send(1L, 1L);

        verify(creditService).hold(1L, 9L, new BigDecimal("100"));
        ArgumentCaptor<Quotation> captor = ArgumentCaptor.forClass(Quotation.class);
        verify(quotationMapper).update(captor.capture(), any(Wrapper.class));
        assertThat(captor.getValue().getCreditHoldAmount()).isEqualByComparingTo("100");
    }

    @Test
    @DisplayName("send: 额度不足 ⇒ 422，不发送")
    void send_creditInsufficient_rejected() {
        Quotation q = quotation("APPROVED", "0.2000");
        q.setFxTo("USD");
        when(quotationMapper.selectById(1L)).thenReturn(q);
        when(creditService.isEnabled()).thenReturn(true);
        org.mockito.Mockito.doThrow(new QuotationException(
            QuotationErrorCode.CREDIT_INSUFFICIENT)).when(creditService)
            .hold(1L, 9L, new BigDecimal("100"));

        assertThatThrownBy(() -> service.send(1L, 1L))
            .isInstanceOf(QuotationException.class)
            .extracting(e -> ((QuotationException) e).getErrorCode())
            .isEqualTo(QuotationErrorCode.CREDIT_INSUFFICIENT);
        verify(quotationMapper, never()).update(any(Quotation.class), any(Wrapper.class));
    }

    @Test
    @DisplayName("withdraw: 释放 send 时占用的授信额")
    void withdraw_releasesHold() {
        Quotation q = quotation("SENT", "0.2000");
        q.setCreditHoldAmount(new BigDecimal("100"));
        when(quotationMapper.selectById(1L)).thenReturn(q);
        when(stateMachineEngine.allowedNext("QUOTATION", "SENT")).thenReturn(List.of("WITHDRAWN"));
        when(quotationMapper.update(any(Quotation.class), any(Wrapper.class))).thenReturn(1);

        service.withdraw(1L, 1L);

        verify(creditService).release(1L, 9L, new BigDecimal("100"));
    }

    @Test
    @DisplayName("4.60 listForCustomer: 按客户过滤 + 仅可见状态集合 + id 倒序")
    void listForCustomer_filtersCustomerAndVisibleStatuses() {
        Quotation q = quotation("SENT", "0.2000");
        when(quotationMapper.selectList(any())).thenReturn(List.of(q));
        when(itemMapper.selectList(any())).thenReturn(List.of());

        List<QuotationDtos.View> rows = service.listForCustomer(1L, 9L, null);

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).quotationNo()).isEqualTo("QT-20261201-000001");
        ArgumentCaptor<Wrapper<Quotation>> cap = ArgumentCaptor.forClass(Wrapper.class);
        verify(quotationMapper).selectList(cap.capture());
        var w = (com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Quotation>) cap.getValue();
        String sql = w.getSqlSegment();
        assertThat(sql).contains("customer_id").contains("quotation_status").contains("ORDER BY id DESC");
        assertThat(w.getParamNameValuePairs().values())
            .contains(1L, 9L, "SENT", "VIEWED", "ACCEPTED", "REJECTED", "EXPIRED");
    }

    @Test
    @DisplayName("4.60 listForCustomer: 指定可见状态过滤；指定内部态直接空列表不查库")
    void listForCustomer_statusFilter_andHiddenStatus() {
        when(quotationMapper.selectList(any())).thenReturn(List.of());

        service.listForCustomer(1L, 9L, "ACCEPTED");
        ArgumentCaptor<Wrapper<Quotation>> cap = ArgumentCaptor.forClass(Wrapper.class);
        verify(quotationMapper).selectList(cap.capture());
        var w = (com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Quotation>) cap.getValue();
        assertThat(w.getSqlSegment()).contains("quotation_status");
        assertThat(w.getParamNameValuePairs().values()).contains(1L, 9L, "ACCEPTED");

        org.mockito.Mockito.clearInvocations(quotationMapper);
        assertThat(service.listForCustomer(1L, 9L, "DRAFT")).isEmpty();
        verify(quotationMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("4.60 getVisibleOwned: 可见状态返回视图；内部态 DRAFT 按 404 隐藏")
    void getVisibleOwned_hidesInternalStatus() {
        Quotation sent = quotation("SENT", "0.2000");
        when(quotationMapper.selectById(1L)).thenReturn(sent);
        when(itemMapper.selectList(any())).thenReturn(List.of());
        assertThat(service.getVisibleOwned(1L, 1L, 9L).quotationNo()).isEqualTo("QT-20261201-000001");

        Quotation draft = quotation("DRAFT", "0.2000");
        when(quotationMapper.selectById(1L)).thenReturn(draft);
        assertThatThrownBy(() -> service.getVisibleOwned(1L, 1L, 9L))
            .isInstanceOf(QuotationException.class)
            .extracting(e -> ((QuotationException) e).getErrorCode())
            .isEqualTo(QuotationErrorCode.QUOTATION_NOT_FOUND);
    }

    // ---------------- 4.62: 试算契约化 ----------------

    @Test
    @DisplayName("4.62 compute: 币种/折扣/覆盖价目行 → 返回契约化 ComputeView（不落库）")
    void compute_usesCurrencyDiscountAndOverrides() {
        when(inquiryMapper.selectById(7L)).thenReturn(inquiry());
        when(baseRateMapper.selectList(any())).thenReturn(List.of());
        when(surchargeMapper.selectList(any())).thenReturn(List.of());

        QuotationDtos.ComputeView view = service.compute(1L, new QuotationDtos.ComputeRequest(
            7L, "USD", new BigDecimal("20"), List.of(
            new QuotationDtos.FeeRuleRequest("OCEAN_FREIGHT", "海运费", "BASE", "TICKET",
                new BigDecimal("200"), new BigDecimal("150"), "USD", "PUBLIC",
                LocalDate.of(2026, 1, 1), null))));

        assertThat(view.lines()).hasSize(1);
        assertThat(view.lines().get(0).feeType()).isEqualTo("OCEAN_FREIGHT");
        assertThat(view.lines().get(0).amount()).isEqualByComparingTo("200.00");
        assertThat(view.lines().get(0).costAmount()).isEqualByComparingTo("150.00");
        assertThat(view.subtotalAmount()).isEqualByComparingTo("200.00");
        assertThat(view.discountAmount()).isEqualByComparingTo("20.00");
        assertThat(view.totalAmount()).isEqualByComparingTo("180.00");
        assertThat(view.costTotal()).isEqualByComparingTo("150.00");
        assertThat(view.grossProfit()).isEqualByComparingTo("30.00");
        assertThat(view.grossMarginPct()).isEqualByComparingTo("0.1667");
        assertThat(view.rateSource()).isEqualTo("PUBLIC");
        verify(quotationMapper, never()).insert(any(Quotation.class));
        verify(itemMapper, never()).insert(any(com.lumen.quotation.entity.QuotationItem.class));
    }

    @Test
    @DisplayName("4.62 compute: 币种/折扣缺省 → CNY + 0")
    void compute_defaultsCurrencyAndDiscount() {
        when(inquiryMapper.selectById(7L)).thenReturn(inquiry());
        when(baseRateMapper.selectList(any())).thenReturn(List.of());
        when(surchargeMapper.selectList(any())).thenReturn(List.of());

        QuotationDtos.ComputeView view = service.compute(1L, new QuotationDtos.ComputeRequest(
            7L, null, null, List.of(new QuotationDtos.FeeRuleRequest("OCEAN_FREIGHT", "海运费",
            "BASE", "TICKET", new BigDecimal("100"), null, "CNY", "PUBLIC",
            LocalDate.of(2026, 1, 1), null))));

        assertThat(view.discountAmount()).isEqualByComparingTo("0.00");
        assertThat(view.totalAmount()).isEqualByComparingTo("100.00");
        assertThat(view.needsApproval()).isFalse();
    }

    @Test
    @DisplayName("4.62 compute: inquiryId 缺失 → 400 PARAM_INVALID；询价不存在 → 404 INQUIRY_NOT_FOUND")
    void compute_validatesInquiry() {
        assertThatThrownBy(() -> service.compute(1L, new QuotationDtos.ComputeRequest(
            null, "CNY", null, null)))
            .isInstanceOf(QuotationException.class)
            .extracting(e -> ((QuotationException) e).getErrorCode())
            .isEqualTo(QuotationErrorCode.PARAM_INVALID);

        when(inquiryMapper.selectById(999L)).thenReturn(null);
        assertThatThrownBy(() -> service.compute(1L, new QuotationDtos.ComputeRequest(
            999L, "CNY", null, null)))
            .isInstanceOf(QuotationException.class)
            .extracting(e -> ((QuotationException) e).getErrorCode())
            .isEqualTo(QuotationErrorCode.INQUIRY_NOT_FOUND);
    }

    // ---------------- 4.62: 费用行手工编辑 ----------------

    @Test
    @DisplayName("4.62 updateItems: DRAFT 重算总额/成本/毛利并替换费用行（金额由后端按 qty×unitPrice 计算）")
    void updateItems_recalculatesTotalsAndReplacesItems() {
        Quotation row = quotation("DRAFT", "0.2000");
        row.setDiscountAmount(new BigDecimal("10"));
        when(quotationMapper.selectById(1L)).thenReturn(row);
        when(itemMapper.selectList(any())).thenReturn(List.of());
        when(quotationMapper.update(any(Quotation.class), any(Wrapper.class))).thenReturn(1);

        QuotationDtos.View view = service.updateItems(1L, 1L, new QuotationDtos.UpdateItemsRequest(
            List.of(
                new QuotationDtos.ItemRequest("OCEAN_FREIGHT", "海运费", "BASE", "TICKET",
                    BigDecimal.ONE, new BigDecimal("200"), new BigDecimal("150"), "USD"),
                new QuotationDtos.ItemRequest("THC", "码头费", "SURCHARGE", "CONTAINER",
                    new BigDecimal("2"), new BigDecimal("50"), new BigDecimal("60"), null)),
            new BigDecimal("30")));

        ArgumentCaptor<Quotation> qCap = ArgumentCaptor.forClass(Quotation.class);
        verify(quotationMapper).update(qCap.capture(), any(Wrapper.class));
        Quotation updated = qCap.getValue();
        assertThat(updated.getSubtotalAmount()).isEqualByComparingTo("300.00");
        assertThat(updated.getDiscountAmount()).isEqualByComparingTo("30.00");
        assertThat(updated.getTotalAmount()).isEqualByComparingTo("270.00");
        assertThat(updated.getCostTotal()).isEqualByComparingTo("210.00");
        assertThat(updated.getGrossProfit()).isEqualByComparingTo("60.00");
        assertThat(updated.getGrossMarginPct()).isEqualByComparingTo("0.2222");
        assertThat(updated.getQuotationStatus()).isEqualTo("DRAFT");

        verify(itemMapper).delete(any(Wrapper.class));
        ArgumentCaptor<com.lumen.quotation.entity.QuotationItem> iCap =
            ArgumentCaptor.forClass(com.lumen.quotation.entity.QuotationItem.class);
        verify(itemMapper, org.mockito.Mockito.times(2)).insert(iCap.capture());
        com.lumen.quotation.entity.QuotationItem first = iCap.getAllValues().get(0);
        assertThat(first.getAmount()).isEqualByComparingTo("200.00");
        assertThat(first.getCurrencyCode()).isEqualTo("USD");
        assertThat(first.getRateSource()).isEqualTo("MANUAL");
        assertThat(first.getQty()).isEqualByComparingTo("1");
        com.lumen.quotation.entity.QuotationItem second = iCap.getAllValues().get(1);
        assertThat(second.getAmount()).isEqualByComparingTo("100.00");
        assertThat(second.getCurrencyCode()).isEqualTo("USD"); // 空白回落报价币种
        assertThat(view.totalAmount()).isEqualByComparingTo("270.00");
        assertThat(view.grossMarginPct()).isEqualByComparingTo("0.2222");
    }

    @Test
    @DisplayName("4.62 updateItems: APPROVAL_REJECTED 可编辑；discountAmount 缺省继承原折扣")
    void updateItems_rejectedStatusEditable_andDiscountInherited() {
        Quotation row = quotation("APPROVAL_REJECTED", "0.0500");
        row.setDiscountAmount(new BigDecimal("10"));
        when(quotationMapper.selectById(1L)).thenReturn(row);
        when(itemMapper.selectList(any())).thenReturn(List.of());
        when(quotationMapper.update(any(Quotation.class), any(Wrapper.class))).thenReturn(1);

        QuotationDtos.View view = service.updateItems(1L, 1L, new QuotationDtos.UpdateItemsRequest(
            List.of(new QuotationDtos.ItemRequest("OCEAN_FREIGHT", "海运费", "BASE", "TICKET",
                BigDecimal.ONE, new BigDecimal("200"), BigDecimal.ZERO, "USD")),
            null));

        ArgumentCaptor<Quotation> qCap = ArgumentCaptor.forClass(Quotation.class);
        verify(quotationMapper).update(qCap.capture(), any(Wrapper.class));
        assertThat(qCap.getValue().getDiscountAmount()).isEqualByComparingTo("10");
        assertThat(qCap.getValue().getTotalAmount()).isEqualByComparingTo("190.00");
        assertThat(view.quotationStatus()).isEqualTo("APPROVAL_REJECTED");
    }

    @Test
    @DisplayName("4.62 updateItems: 非 DRAFT/APPROVAL_REJECTED → 409 STATE_TRANSITION_INVALID")
    void updateItems_rejectsNonEditableStatus() {
        when(quotationMapper.selectById(1L)).thenReturn(quotation("SENT", "0.2000"));

        assertThatThrownBy(() -> service.updateItems(1L, 1L, new QuotationDtos.UpdateItemsRequest(
            List.of(new QuotationDtos.ItemRequest("OCEAN_FREIGHT", "海运费", "BASE", "TICKET",
                BigDecimal.ONE, new BigDecimal("200"), null, "USD")), null)))
            .isInstanceOf(QuotationException.class)
            .extracting(e -> ((QuotationException) e).getErrorCode())
            .isEqualTo(QuotationErrorCode.STATE_TRANSITION_INVALID);
        verify(itemMapper, never()).delete(any(Wrapper.class));
        verify(quotationMapper, never()).update(any(Quotation.class), any(Wrapper.class));
    }

    @Test
    @DisplayName("4.62 updateItems: 空费用行 → 422 EMPTY_ITEMS")
    void updateItems_rejectsEmptyItems() {
        when(quotationMapper.selectById(1L)).thenReturn(quotation("DRAFT", "0.2000"));

        assertThatThrownBy(() -> service.updateItems(1L, 1L,
            new QuotationDtos.UpdateItemsRequest(List.of(), null)))
            .isInstanceOf(QuotationException.class)
            .extracting(e -> ((QuotationException) e).getErrorCode())
            .isEqualTo(QuotationErrorCode.EMPTY_ITEMS);
    }

    @Test
    @DisplayName("4.62 updateItems: 总额 ≤ 0 → 422 QUOTATION_ZERO_PRICE")
    void updateItems_rejectsZeroTotal() {
        when(quotationMapper.selectById(1L)).thenReturn(quotation("DRAFT", "0.2000"));

        assertThatThrownBy(() -> service.updateItems(1L, 1L, new QuotationDtos.UpdateItemsRequest(
            List.of(new QuotationDtos.ItemRequest("OCEAN_FREIGHT", "海运费", "BASE", "TICKET",
                BigDecimal.ONE, new BigDecimal("50"), null, "USD")),
            new BigDecimal("50"))))
            .isInstanceOf(QuotationException.class)
            .extracting(e -> ((QuotationException) e).getErrorCode())
            .isEqualTo(QuotationErrorCode.QUOTATION_ZERO_PRICE);
    }

    @Test
    @DisplayName("4.62 updateItems: 缺 feeType/feeName/calcBasis、负数量/负折扣 → 400 PARAM_INVALID")
    void updateItems_rejectsInvalidParams() {
        when(quotationMapper.selectById(1L)).thenReturn(quotation("DRAFT", "0.2000"));

        assertThatThrownBy(() -> service.updateItems(1L, 1L, new QuotationDtos.UpdateItemsRequest(
            List.of(new QuotationDtos.ItemRequest(" ", "海运费", "BASE", "TICKET",
                BigDecimal.ONE, BigDecimal.TEN, null, "USD")), null)))
            .isInstanceOf(QuotationException.class)
            .extracting(e -> ((QuotationException) e).getErrorCode())
            .isEqualTo(QuotationErrorCode.PARAM_INVALID);

        assertThatThrownBy(() -> service.updateItems(1L, 1L, new QuotationDtos.UpdateItemsRequest(
            List.of(new QuotationDtos.ItemRequest("OCEAN_FREIGHT", "海运费", "BASE", "TICKET",
                new BigDecimal("-1"), BigDecimal.TEN, null, "USD")), null)))
            .isInstanceOf(QuotationException.class)
            .extracting(e -> ((QuotationException) e).getErrorCode())
            .isEqualTo(QuotationErrorCode.PARAM_INVALID);

        assertThatThrownBy(() -> service.updateItems(1L, 1L, new QuotationDtos.UpdateItemsRequest(
            List.of(new QuotationDtos.ItemRequest("OCEAN_FREIGHT", "海运费", "BASE", "TICKET",
                BigDecimal.ONE, BigDecimal.TEN, null, "USD")),
            new BigDecimal("-5"))))
            .isInstanceOf(QuotationException.class)
            .extracting(e -> ((QuotationException) e).getErrorCode())
            .isEqualTo(QuotationErrorCode.PARAM_INVALID);
    }

    @Test
    @DisplayName("4.62 submit: APPROVAL_REJECTED → PENDING_APPROVAL（resubmit）并发布 quotation.submitted")
    void submit_fromApprovalRejected_resubmits() {
        when(quotationMapper.selectById(1L)).thenReturn(quotation("APPROVAL_REJECTED", "0.2000"));
        when(stateMachineEngine.allowedNext("QUOTATION", "APPROVAL_REJECTED"))
            .thenReturn(List.of("PENDING_APPROVAL"));
        when(quotationMapper.update(any(Quotation.class), any(Wrapper.class))).thenReturn(1);

        QuotationDtos.View view = service.submit(1L, 1L);

        assertThat(view.quotationStatus()).isEqualTo("PENDING_APPROVAL");
        assertThat(view.approvalStatus()).isEqualTo("PENDING_APPROVAL");
        ArgumentCaptor<com.lumen.extension.outbox.DomainEvent> event =
            ArgumentCaptor.forClass(com.lumen.extension.outbox.DomainEvent.class);
        verify(eventBus).publish(event.capture());
        assertThat(event.getValue().eventType()).isEqualTo(QuotationEvent.SUBMITTED);
    }

    @Test
    @DisplayName("4.62 submit: 其它状态（APPROVED）→ 409 STATE_TRANSITION_INVALID")
    void submit_fromOtherStatus_rejected() {
        when(quotationMapper.selectById(1L)).thenReturn(quotation("APPROVED", "0.2000"));

        assertThatThrownBy(() -> service.submit(1L, 1L))
            .isInstanceOf(QuotationException.class)
            .extracting(e -> ((QuotationException) e).getErrorCode())
            .isEqualTo(QuotationErrorCode.STATE_TRANSITION_INVALID);
    }

    private static Inquiry inquiry() {
        Inquiry inq = new Inquiry();
        inq.setId(7L);
        inq.setTenantId(1L);
        inq.setCustomerId(9L);
        inq.setType("SEA");
        inq.setOriginPort("SHA");
        inq.setDestPort("LAX");
        inq.setContainerType("40HC");
        inq.setContainerQty(2);
        inq.setTotalQty(BigDecimal.TEN);
        inq.setTotalWeightKg(BigDecimal.valueOf(1000));
        inq.setTotalVolumeCbm(BigDecimal.TEN);
        inq.setEtd(LocalDate.of(2026, 12, 20));
        return inq;
    }

    private static Quotation quotation(String status, String margin) {
        Quotation q = new Quotation();
        q.setId(1L);
        q.setTenantId(1L);
        q.setCustomerId(9L);
        q.setInquiryId(7L);
        q.setQuotationNo("QT-20261201-000001");
        q.setQuotationStatus(status);
        q.setApprovalStatus(status);
        q.setGrossMarginPct(new BigDecimal(margin));
        q.setTotalAmount(new BigDecimal("100"));
        q.setCurrencyCode("USD");
        q.setFxFrom("USD");
        q.setFxTo("CNY");
        q.setEtd(LocalDate.of(2026, 12, 20));
        q.setValidDays(7);
        return q;
    }
}
