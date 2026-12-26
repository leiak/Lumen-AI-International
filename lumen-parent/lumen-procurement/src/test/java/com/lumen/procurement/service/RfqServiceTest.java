package com.lumen.procurement.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.procurement.ProcurementErrorCode;
import com.lumen.procurement.ProcurementException;
import com.lumen.procurement.dto.RfqDtos;
import com.lumen.procurement.entity.PurchaseOrder;
import com.lumen.procurement.entity.PurchaseOrderItem;
import com.lumen.procurement.entity.PurchaseRequest;
import com.lumen.procurement.entity.PurchaseSupplier;
import com.lumen.procurement.entity.Rfq;
import com.lumen.procurement.entity.RfqItem;
import com.lumen.procurement.entity.RfqQuote;
import com.lumen.procurement.entity.RfqQuoteItem;
import com.lumen.procurement.entity.RfqSupplier;
import com.lumen.procurement.event.ProcurementEvent;
import com.lumen.procurement.mapper.PurchaseOrderItemMapper;
import com.lumen.procurement.mapper.PurchaseOrderMapper;
import com.lumen.procurement.mapper.PurchaseRequestMapper;
import com.lumen.procurement.mapper.PurchaseSupplierMapper;
import com.lumen.procurement.mapper.RfqItemMapper;
import com.lumen.procurement.mapper.RfqMapper;
import com.lumen.procurement.mapper.RfqQuoteItemMapper;
import com.lumen.procurement.mapper.RfqQuoteMapper;
import com.lumen.procurement.mapper.RfqSupplierMapper;
import com.lumen.procurement.service.impl.RfqServiceImpl;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 4.52 采购询比价与多轮报价服务单测（RED→GREEN）. */
@ExtendWith(MockitoExtension.class)
class RfqServiceTest {

    private static final long TENANT = 1L;
    private static final long RFQ_ID = 500L;
    private static final long SUPPLIER_A = 9L;
    private static final long SUPPLIER_B = 10L;
    private static final long OPERATOR = 42L;

    @Mock RfqMapper rfqMapper;
    @Mock RfqItemMapper rfqItemMapper;
    @Mock RfqSupplierMapper rfqSupplierMapper;
    @Mock RfqQuoteMapper quoteMapper;
    @Mock RfqQuoteItemMapper quoteItemMapper;
    @Mock PurchaseSupplierMapper supplierMapper;
    @Mock PurchaseRequestMapper requestMapper;
    @Mock PurchaseOrderMapper orderMapper;
    @Mock PurchaseOrderItemMapper orderItemMapper;
    @Mock NumberGenerator numberGenerator;
    @Mock StateMachineEngine stateMachineEngine;
    @Mock EventBus eventBus;

    private RfqServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new RfqServiceImpl(rfqMapper, rfqItemMapper, rfqSupplierMapper, quoteMapper,
                quoteItemMapper, supplierMapper, requestMapper, orderMapper, orderItemMapper,
                numberGenerator, stateMachineEngine, eventBus);
    }

    // ---------------------------- create ----------------------------

    @Test
    @DisplayName("create：明细/供应商/关联 PR 校验逐项拒绝")
    void createValidatesInputs() {
        assertCode(() -> service.create(TENANT, new RfqDtos.CreateRequest(" ", null, "CNY", null,
                null, List.of(item("SKU-A", 1)), List.of(SUPPLIER_A)), OPERATOR),
                ProcurementErrorCode.PARAM_INVALID);
        assertCode(() -> service.create(TENANT, req(List.of(), List.of(SUPPLIER_A)), OPERATOR),
                ProcurementErrorCode.RFQ_ITEMS_INVALID);
        assertCode(() -> service.create(TENANT, req(List.of(item("SKU-A", 0)), List.of(SUPPLIER_A)), OPERATOR),
                ProcurementErrorCode.RFQ_ITEMS_INVALID);
        assertCode(() -> service.create(TENANT, req(List.of(item("SKU-A", 1), item("SKU-A", 2)),
                List.of(SUPPLIER_A)), OPERATOR), ProcurementErrorCode.RFQ_ITEMS_INVALID);
        assertCode(() -> service.create(TENANT, req(List.of(item("SKU-A", 1)), List.of()), OPERATOR),
                ProcurementErrorCode.RFQ_SUPPLIERS_INVALID);
        assertCode(() -> service.create(TENANT, req(List.of(item("SKU-A", 1)),
                List.of(SUPPLIER_A, SUPPLIER_A)), OPERATOR), ProcurementErrorCode.RFQ_SUPPLIERS_INVALID);

        when(supplierMapper.selectById(SUPPLIER_A)).thenReturn(null);
        assertCode(() -> service.create(TENANT, req(List.of(item("SKU-A", 1)), List.of(SUPPLIER_A)), OPERATOR),
                ProcurementErrorCode.RFQ_SUPPLIERS_INVALID);

        PurchaseSupplier suspended = supplier(SUPPLIER_A, "SUSPENDED");
        when(supplierMapper.selectById(SUPPLIER_A)).thenReturn(suspended);
        assertCode(() -> service.create(TENANT, req(List.of(item("SKU-A", 1)), List.of(SUPPLIER_A)), OPERATOR),
                ProcurementErrorCode.SUPPLIER_INACTIVE);

        PurchaseSupplier active = supplier(SUPPLIER_A, "ACTIVE");
        when(supplierMapper.selectById(SUPPLIER_A)).thenReturn(active);
        PurchaseRequest pr = new PurchaseRequest();
        pr.setId(77L);
        pr.setTenantId(TENANT);
        pr.setRequestStatus("DRAFT");
        when(requestMapper.selectById(77L)).thenReturn(pr);
        RfqDtos.CreateRequest withPr = new RfqDtos.CreateRequest("询价", 77L, "CNY", null, null,
                List.of(item("SKU-A", 1)), List.of(SUPPLIER_A));
        assertCode(() -> service.create(TENANT, withPr, OPERATOR), ProcurementErrorCode.RFQ_PR_INVALID);
    }

    @Test
    @DisplayName("create：落 DRAFT 单 + 明细 + 受邀供应商，发 pu.rfqCreated")
    void createPersistsDraftAndPublishes() {
        when(supplierMapper.selectById(SUPPLIER_A)).thenReturn(supplier(SUPPLIER_A, "ACTIVE"));
        when(numberGenerator.generate("RFQ")).thenReturn("RFQ-20261226-0001");
        when(rfqMapper.insert(any(Rfq.class))).thenAnswer(inv -> {
            Rfq r = inv.getArgument(0);
            r.setId(RFQ_ID);
            return 1;
        });
        RfqItem savedItem = rfqItem("SKU-A", "10");
        RfqSupplier savedSupplier = new RfqSupplier();
        savedSupplier.setRfqId(RFQ_ID);
        savedSupplier.setSupplierId(SUPPLIER_A);
        when(rfqItemMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(savedItem));
        when(rfqSupplierMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(savedSupplier));

        RfqDtos.View view = service.create(TENANT,
                req(List.of(item("SKU-A", 10)), List.of(SUPPLIER_A)), OPERATOR);

        assertThat(view.id()).isEqualTo(RFQ_ID);
        assertThat(view.rfqNo()).isEqualTo("RFQ-20261226-0001");
        assertThat(view.rfqStatus()).isEqualTo("DRAFT");
        assertThat(view.currentRound()).isEqualTo(1);
        assertThat(view.items()).hasSize(1);
        assertThat(view.supplierIds()).containsExactly(SUPPLIER_A);

        ArgumentCaptor<Rfq> rfqCap = ArgumentCaptor.forClass(Rfq.class);
        verify(rfqMapper).insert(rfqCap.capture());
        assertThat(rfqCap.getValue().getRfqStatus()).isEqualTo("DRAFT");
        assertThat(rfqCap.getValue().getCurrencyCode()).isEqualTo("CNY");
        verify(rfqItemMapper).insert(any(RfqItem.class));
        verify(rfqSupplierMapper).insert(any(RfqSupplier.class));

        ProcurementEvent event = capturedEvent();
        assertThat(event.eventType()).isEqualTo(ProcurementEvent.PU_RFQ_CREATED);
        assertThat(event.aggregateType()).isEqualTo("RFQ");
        assertThat(event.aggregateId()).isEqualTo(String.valueOf(RFQ_ID));
    }

    // ---------------------------- open ----------------------------

    @Test
    @DisplayName("open：DRAFT → OPEN；过期截止时间/非 DRAFT 拒绝")
    void openTransitionsAndRejectsInvalid() {
        Rfq draft = rfq("DRAFT", 1, null);
        when(rfqMapper.selectById(RFQ_ID)).thenReturn(draft);
        when(rfqItemMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        when(rfqSupplierMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());

        RfqDtos.View view = service.open(TENANT, RFQ_ID, OPERATOR);
        assertThat(view.rfqStatus()).isEqualTo("OPEN");
        verify(stateMachineEngine).assertTransition("RFQ", "DRAFT", "OPEN");
        assertThat(capturedEvent().eventType()).isEqualTo(ProcurementEvent.PU_RFQ_OPENED);

        Rfq expired = rfq("DRAFT", 1, LocalDateTime.now().minusHours(1));
        when(rfqMapper.selectById(RFQ_ID)).thenReturn(expired);
        assertCode(() -> service.open(TENANT, RFQ_ID, OPERATOR), ProcurementErrorCode.RFQ_STATE_INVALID);

        Rfq alreadyOpen = rfq("OPEN", 1, null);
        when(rfqMapper.selectById(RFQ_ID)).thenReturn(alreadyOpen);
        assertCode(() -> service.open(TENANT, RFQ_ID, OPERATOR), ProcurementErrorCode.RFQ_STATE_INVALID);
    }

    // ---------------------------- submitQuote ----------------------------

    @Test
    @DisplayName("submitQuote：未受邀/明细不齐/未知 SKU/负单价 逐项拒绝")
    void submitQuoteValidatesInvitationAndItems() {
        when(rfqMapper.selectById(RFQ_ID)).thenReturn(rfq("OPEN", 1, null));
        when(rfqSupplierMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(0L);
        assertCode(() -> service.submitQuote(TENANT, RFQ_ID, quoteReq(SUPPLIER_A,
                List.of(price("SKU-A", "2"))), OPERATOR), ProcurementErrorCode.RFQ_SUPPLIER_NOT_INVITED);

        when(rfqSupplierMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(1L);
        when(rfqItemMapper.selectList(any(LambdaQueryWrapper.class)))
                .thenReturn(List.of(rfqItem("SKU-A", "10"), rfqItem("SKU-B", "5")));

        // 少报一个 SKU
        assertCode(() -> service.submitQuote(TENANT, RFQ_ID,
                quoteReq(SUPPLIER_A, List.of(price("SKU-A", "2"))), OPERATOR),
                ProcurementErrorCode.RFQ_QUOTE_ITEMS_INVALID);
        // 未知 SKU
        assertCode(() -> service.submitQuote(TENANT, RFQ_ID,
                quoteReq(SUPPLIER_A, List.of(price("SKU-A", "2"), price("SKU-X", "1"))), OPERATOR),
                ProcurementErrorCode.RFQ_QUOTE_ITEMS_INVALID);
        // 重复 SKU
        assertCode(() -> service.submitQuote(TENANT, RFQ_ID,
                quoteReq(SUPPLIER_A, List.of(price("SKU-A", "2"), price("SKU-A", "3"))), OPERATOR),
                ProcurementErrorCode.RFQ_QUOTE_ITEMS_INVALID);
        // 负单价
        assertCode(() -> service.submitQuote(TENANT, RFQ_ID,
                quoteReq(SUPPLIER_A, List.of(price("SKU-A", "-1"), price("SKU-B", "1"))), OPERATOR),
                ProcurementErrorCode.RFQ_QUOTE_ITEMS_INVALID);
        // 负交期
        assertCode(() -> service.submitQuote(TENANT, RFQ_ID,
                new RfqDtos.SubmitQuoteRequest(SUPPLIER_A, -1, LocalDate.now(),
                        null, List.of(price("SKU-A", "2"), price("SKU-B", "3"))), OPERATOR),
                ProcurementErrorCode.PARAM_INVALID);
    }

    @Test
    @DisplayName("submitQuote：首轮新建报价，按 RFQ 数量计算金额与合计，发 pu.rfqQuoteSubmitted")
    void submitQuoteCreatesNewQuote() {
        when(rfqMapper.selectById(RFQ_ID)).thenReturn(rfq("OPEN", 1, null));
        when(rfqSupplierMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(1L);
        when(rfqItemMapper.selectList(any(LambdaQueryWrapper.class)))
                .thenReturn(List.of(rfqItem("SKU-A", "10"), rfqItem("SKU-B", "5")));
        when(quoteMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(null);
        when(quoteMapper.insert(any(RfqQuote.class))).thenAnswer(inv -> {
            RfqQuote q = inv.getArgument(0);
            q.setId(900L);
            return 1;
        });
        when(quoteItemMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(
                quoteItem("SKU-A", "10", "2", "20.0000"),
                quoteItem("SKU-B", "5", "3", "15.0000")));

        RfqDtos.QuoteView view = service.submitQuote(TENANT, RFQ_ID,
                quoteReq(SUPPLIER_A, List.of(price("SKU-A", "2"), price("SKU-B", "3"))), OPERATOR);

        assertThat(view.id()).isEqualTo(900L);
        assertThat(view.roundNo()).isEqualTo(1);
        assertThat(view.quoteStatus()).isEqualTo("SUBMITTED");
        assertThat(view.revision()).isEqualTo(1);
        assertThat(view.totalAmount()).isEqualByComparingTo("35.0000");
        assertThat(view.items()).hasSize(2);

        ArgumentCaptor<RfqQuote> quoteCap = ArgumentCaptor.forClass(RfqQuote.class);
        verify(quoteMapper).insert(quoteCap.capture());
        assertThat(quoteCap.getValue().getTotalAmount()).isEqualByComparingTo("35.0000");
        assertThat(quoteCap.getValue().getRoundNo()).isEqualTo(1);
        assertThat(quoteCap.getValue().getSupplierId()).isEqualTo(SUPPLIER_A);
        verify(quoteItemMapper, org.mockito.Mockito.times(2)).insert(any(RfqQuoteItem.class));

        ProcurementEvent event = capturedEvent();
        assertThat(event.eventType()).isEqualTo(ProcurementEvent.PU_RFQ_QUOTE_SUBMITTED);
        assertThat(event.aggregateType()).isEqualTo("RFQ_QUOTE");
        assertThat(event.aggregateId()).isEqualTo("900");
    }

    @Test
    @DisplayName("submitQuote：同轮已 SUBMITTED 就地修订（revision+1、替换明细）；已撤回拒绝")
    void submitQuoteRevisesOrRejectsExisting() {
        when(rfqMapper.selectById(RFQ_ID)).thenReturn(rfq("OPEN", 2, null));
        when(rfqSupplierMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(1L);
        when(rfqItemMapper.selectList(any(LambdaQueryWrapper.class)))
                .thenReturn(List.of(rfqItem("SKU-A", "10")));
        RfqQuote existing = quote(901L, 2, SUPPLIER_A, "SUBMITTED", "10.0000");
        when(quoteMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(existing);
        RfqQuoteItem existingLine = quoteItem("SKU-A", "10", "1", "10.0000");
        when(quoteItemMapper.selectList(any(LambdaQueryWrapper.class)))
                .thenReturn(List.of(existingLine));

        RfqDtos.QuoteView view = service.submitQuote(TENANT, RFQ_ID,
                quoteReq(SUPPLIER_A, List.of(price("SKU-A", "1.5"))), OPERATOR);

        assertThat(view.id()).isEqualTo(901L);
        assertThat(view.revision()).isEqualTo(2);
        assertThat(view.totalAmount()).isEqualByComparingTo("15.0000");
        assertThat(view.items().get(0).unitPrice()).isEqualByComparingTo("1.5");
        verify(quoteMapper).updateById(existing);
        verify(quoteItemMapper).updateById(existingLine);
        verify(quoteMapper, never()).insert(any(RfqQuote.class));
        assertThat(capturedEvent().eventType()).isEqualTo(ProcurementEvent.PU_RFQ_QUOTE_SUBMITTED);

        RfqQuote withdrawn = quote(901L, 2, SUPPLIER_A, "WITHDRAWN", "10.0000");
        when(quoteMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(withdrawn);
        assertCode(() -> service.submitQuote(TENANT, RFQ_ID,
                quoteReq(SUPPLIER_A, List.of(price("SKU-A", "1.5"))), OPERATOR),
                ProcurementErrorCode.RFQ_QUOTE_STATE_INVALID);
    }

    // ---------------------------- withdrawQuote ----------------------------

    @Test
    @DisplayName("withdrawQuote：SUBMITTED → WITHDRAWN；非 SUBMITTED/跨单拒绝")
    void withdrawQuoteTransitions() {
        when(rfqMapper.selectById(RFQ_ID)).thenReturn(rfq("OPEN", 1, null));
        RfqQuote submitted = quote(901L, 1, SUPPLIER_A, "SUBMITTED", "10.0000");
        when(quoteMapper.selectById(901L)).thenReturn(submitted);
        when(quoteItemMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());

        RfqDtos.QuoteView view = service.withdrawQuote(TENANT, RFQ_ID, 901L, OPERATOR);
        assertThat(view.quoteStatus()).isEqualTo("WITHDRAWN");
        verify(stateMachineEngine).assertTransition("RFQ_QUOTE", "SUBMITTED", "WITHDRAWN");
        assertThat(capturedEvent().eventType()).isEqualTo(ProcurementEvent.PU_RFQ_QUOTE_WITHDRAWN);

        RfqQuote awarded = quote(902L, 1, SUPPLIER_A, "AWARDED", "10.0000");
        when(quoteMapper.selectById(902L)).thenReturn(awarded);
        assertCode(() -> service.withdrawQuote(TENANT, RFQ_ID, 902L, OPERATOR),
                ProcurementErrorCode.RFQ_QUOTE_STATE_INVALID);

        RfqQuote otherRfq = quote(903L, 1, SUPPLIER_A, "SUBMITTED", "10.0000");
        otherRfq.setRfqId(999L);
        when(quoteMapper.selectById(903L)).thenReturn(otherRfq);
        assertCode(() -> service.withdrawQuote(TENANT, RFQ_ID, 903L, OPERATOR),
                ProcurementErrorCode.RFQ_QUOTE_NOT_FOUND);
    }

    // ---------------------------- closeRound / nextRound ----------------------------

    @Test
    @DisplayName("closeRound：无有效报价拒绝；有报价 OPEN → CLOSED")
    void closeRoundRequiresQuote() {
        when(rfqMapper.selectById(RFQ_ID)).thenReturn(rfq("OPEN", 1, null));
        when(quoteMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(0L);
        assertCode(() -> service.closeRound(TENANT, RFQ_ID, OPERATOR), ProcurementErrorCode.RFQ_NO_QUOTES);

        when(quoteMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(1L);
        when(rfqItemMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        when(rfqSupplierMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        RfqDtos.View view = service.closeRound(TENANT, RFQ_ID, OPERATOR);
        assertThat(view.rfqStatus()).isEqualTo("CLOSED");
        verify(stateMachineEngine).assertTransition("RFQ", "OPEN", "CLOSED");
        assertThat(capturedEvent().eventType()).isEqualTo(ProcurementEvent.PU_RFQ_ROUND_CLOSED);
    }

    @Test
    @DisplayName("nextRound：CLOSED → OPEN 且轮次 +1；非 CLOSED 拒绝")
    void nextRoundIncrements() {
        when(rfqMapper.selectById(RFQ_ID)).thenReturn(rfq("CLOSED", 1, null));
        when(rfqItemMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        when(rfqSupplierMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());

        RfqDtos.View view = service.nextRound(TENANT, RFQ_ID, OPERATOR);
        assertThat(view.currentRound()).isEqualTo(2);
        assertThat(view.rfqStatus()).isEqualTo("OPEN");
        verify(stateMachineEngine).assertTransition("RFQ", "CLOSED", "OPEN");
        ProcurementEvent event = capturedEvent();
        assertThat(event.eventType()).isEqualTo(ProcurementEvent.PU_RFQ_OPENED);
        assertThat(event.getReason()).contains("round=2");

        when(rfqMapper.selectById(RFQ_ID)).thenReturn(rfq("OPEN", 2, null));
        assertCode(() -> service.nextRound(TENANT, RFQ_ID, OPERATOR), ProcurementErrorCode.RFQ_STATE_INVALID);
    }

    // ---------------------------- award ----------------------------

    @Test
    @DisplayName("award：中标 SUBMITTED → AWARDED，同轮其余 → NOT_AWARDED，回写 RFQ")
    void awardMarksWinnerAndOthers() {
        when(rfqMapper.selectById(RFQ_ID)).thenReturn(rfq("CLOSED", 2, null));
        RfqQuote winner = quote(901L, 2, SUPPLIER_A, "SUBMITTED", "30.0000");
        RfqQuote other = quote(902L, 2, SUPPLIER_B, "SUBMITTED", "40.0000");
        when(quoteMapper.selectById(901L)).thenReturn(winner);
        when(quoteMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(winner, other));
        when(rfqItemMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        when(rfqSupplierMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());

        RfqDtos.View view = service.award(TENANT, RFQ_ID, new RfqDtos.AwardRequest(901L), OPERATOR);

        assertThat(view.rfqStatus()).isEqualTo("AWARDED");
        assertThat(view.awardedQuoteId()).isEqualTo(901L);
        assertThat(view.awardedSupplierId()).isEqualTo(SUPPLIER_A);
        assertThat(view.awardedAmount()).isEqualByComparingTo("30.0000");
        assertThat(winner.getQuoteStatus()).isEqualTo("AWARDED");
        assertThat(other.getQuoteStatus()).isEqualTo("NOT_AWARDED");
        verify(stateMachineEngine).assertTransition("RFQ", "CLOSED", "AWARDED");
        verify(stateMachineEngine).assertTransition("RFQ_QUOTE", "SUBMITTED", "NOT_AWARDED");
        ProcurementEvent event = capturedEvent();
        assertThat(event.eventType()).isEqualTo(ProcurementEvent.PU_RFQ_AWARDED);
        assertThat(event.aggregateType()).isEqualTo("RFQ");
    }

    @Test
    @DisplayName("award：上一轮报价/已撤回报价/跨单报价均拒绝")
    void awardRejectsIneligibleQuote() {
        when(rfqMapper.selectById(RFQ_ID)).thenReturn(rfq("CLOSED", 2, null));
        RfqQuote oldRound = quote(901L, 1, SUPPLIER_A, "SUBMITTED", "30.0000");
        when(quoteMapper.selectById(901L)).thenReturn(oldRound);
        assertCode(() -> service.award(TENANT, RFQ_ID, new RfqDtos.AwardRequest(901L), OPERATOR),
                ProcurementErrorCode.RFQ_QUOTE_NOT_AWARDABLE);

        RfqQuote withdrawn = quote(902L, 2, SUPPLIER_A, "WITHDRAWN", "30.0000");
        when(quoteMapper.selectById(902L)).thenReturn(withdrawn);
        assertCode(() -> service.award(TENANT, RFQ_ID, new RfqDtos.AwardRequest(902L), OPERATOR),
                ProcurementErrorCode.RFQ_QUOTE_NOT_AWARDABLE);

        RfqQuote otherRfq = quote(903L, 2, SUPPLIER_A, "SUBMITTED", "30.0000");
        otherRfq.setRfqId(999L);
        when(quoteMapper.selectById(903L)).thenReturn(otherRfq);
        assertCode(() -> service.award(TENANT, RFQ_ID, new RfqDtos.AwardRequest(903L), OPERATOR),
                ProcurementErrorCode.RFQ_QUOTE_NOT_FOUND);
    }

    // ---------------------------- cancel ----------------------------

    @Test
    @DisplayName("cancel：OPEN → CANCELLED 记录原因；已授标不可取消")
    void cancelTransitionsAllowedStates() {
        when(rfqMapper.selectById(RFQ_ID)).thenReturn(rfq("OPEN", 1, null));
        when(rfqItemMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        when(rfqSupplierMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());

        RfqDtos.View view = service.cancel(TENANT, RFQ_ID, "需求取消", OPERATOR);
        assertThat(view.rfqStatus()).isEqualTo("CANCELLED");
        assertThat(view.cancelReason()).isEqualTo("需求取消");
        verify(stateMachineEngine).assertTransition("RFQ", "OPEN", "CANCELLED");
        assertThat(capturedEvent().eventType()).isEqualTo(ProcurementEvent.PU_RFQ_CANCELLED);

        when(rfqMapper.selectById(RFQ_ID)).thenReturn(rfq("AWARDED", 2, null));
        assertCode(() -> service.cancel(TENANT, RFQ_ID, "不可取消", OPERATOR),
                ProcurementErrorCode.RFQ_STATE_INVALID);
        verify(stateMachineEngine, never()).assertTransition("RFQ", "AWARDED", "CANCELLED");
    }

    // ---------------------------- convertToPo ----------------------------

    @Test
    @DisplayName("convertToPo：AWARDED 生成 DRAFT PO + 明细，回写 po_id，发 pu.rfqConverted")
    void convertToPoCreatesDraftOrder() {
        Rfq rfq = rfq("AWARDED", 2, null);
        rfq.setRfqNo("RFQ-20261226-0001");
        rfq.setAwardedQuoteId(901L);
        rfq.setAwardedSupplierId(SUPPLIER_A);
        rfq.setAwardedAmount(new BigDecimal("30.0000"));
        when(rfqMapper.selectById(RFQ_ID)).thenReturn(rfq);
        RfqQuote winner = quote(901L, 2, SUPPLIER_A, "AWARDED", "30.0000");
        when(quoteMapper.selectById(901L)).thenReturn(winner);
        when(supplierMapper.selectById(SUPPLIER_A)).thenReturn(supplier(SUPPLIER_A, "ACTIVE"));
        when(quoteItemMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(
                quoteItem("SKU-A", "10", "2", "20.0000"),
                quoteItem("SKU-B", "5", "2", "10.0000")));
        when(numberGenerator.generate("PO")).thenReturn("PO-20261226-0001");
        when(orderMapper.insert(any(PurchaseOrder.class))).thenAnswer(inv -> {
            PurchaseOrder po = inv.getArgument(0);
            po.setId(700L);
            return 1;
        });
        when(rfqItemMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        when(rfqSupplierMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());

        RfqDtos.View view = service.convertToPo(TENANT, RFQ_ID, OPERATOR);
        assertThat(view.poId()).isEqualTo(700L);

        ArgumentCaptor<PurchaseOrder> poCap = ArgumentCaptor.forClass(PurchaseOrder.class);
        verify(orderMapper).insert(poCap.capture());
        PurchaseOrder po = poCap.getValue();
        assertThat(po.getPoNo()).isEqualTo("PO-20261226-0001");
        assertThat(po.getPrId()).isNull();
        assertThat(po.getSupplierId()).isEqualTo(SUPPLIER_A);
        assertThat(po.getPoStatus()).isEqualTo("DRAFT");
        assertThat(po.getOrderAmount()).isEqualByComparingTo("30.0000");
        assertThat(po.getRemark()).contains("RFQ-20261226-0001");

        ArgumentCaptor<PurchaseOrderItem> itemCap = ArgumentCaptor.forClass(PurchaseOrderItem.class);
        verify(orderItemMapper, org.mockito.Mockito.times(2)).insert(itemCap.capture());
        assertThat(itemCap.getAllValues()).allSatisfy(line -> {
            assertThat(line.getPoId()).isEqualTo(700L);
            assertThat(line.getReceivedQty()).isEqualByComparingTo("0");
            assertThat(line.getQualityStatus()).isEqualTo("PENDING");
        });
        verify(rfqMapper).updateById(rfq);
        assertThat(rfq.getPoId()).isEqualTo(700L);
        ProcurementEvent event = capturedEvent();
        assertThat(event.eventType()).isEqualTo(ProcurementEvent.PU_RFQ_CONVERTED);
    }

    @Test
    @DisplayName("convertToPo：已转单幂等返回；未授标拒绝；供应商停用拒绝")
    void convertToPoIdempotentAndGuards() {
        Rfq converted = rfq("AWARDED", 2, null);
        converted.setPoId(700L);
        when(rfqMapper.selectById(RFQ_ID)).thenReturn(converted);
        when(rfqItemMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        when(rfqSupplierMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());

        RfqDtos.View view = service.convertToPo(TENANT, RFQ_ID, OPERATOR);
        assertThat(view.poId()).isEqualTo(700L);
        verify(orderMapper, never()).insert(any(PurchaseOrder.class));
        verify(quoteMapper, never()).selectById(any());

        when(rfqMapper.selectById(RFQ_ID)).thenReturn(rfq("OPEN", 1, null));
        assertCode(() -> service.convertToPo(TENANT, RFQ_ID, OPERATOR),
                ProcurementErrorCode.RFQ_NOT_AWARDED);

        Rfq awarded = rfq("AWARDED", 2, null);
        awarded.setAwardedQuoteId(901L);
        awarded.setAwardedSupplierId(SUPPLIER_A);
        when(rfqMapper.selectById(RFQ_ID)).thenReturn(awarded);
        when(quoteMapper.selectById(901L)).thenReturn(quote(901L, 2, SUPPLIER_A, "AWARDED", "30.0000"));
        when(supplierMapper.selectById(SUPPLIER_A)).thenReturn(supplier(SUPPLIER_A, "SUSPENDED"));
        assertCode(() -> service.convertToPo(TENANT, RFQ_ID, OPERATOR),
                ProcurementErrorCode.SUPPLIER_INACTIVE);
    }

    // ---------------------------- reads ----------------------------

    @Test
    @DisplayName("quotes / compare：指定轮次报价与按金额升序排名")
    void quotesAndCompare() {
        when(rfqMapper.selectById(RFQ_ID)).thenReturn(rfq("CLOSED", 2, null));
        RfqQuote q1 = quote(901L, 2, SUPPLIER_A, "SUBMITTED", "50.0000");
        RfqQuote q2 = quote(902L, 2, SUPPLIER_B, "SUBMITTED", "30.0000");
        RfqQuote q3 = quote(903L, 2, 11L, "WITHDRAWN", "40.0000");
        when(quoteMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(q1, q2, q3));
        when(quoteItemMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());

        List<RfqDtos.QuoteView> quotes = service.quotes(TENANT, RFQ_ID, 2, null);
        assertThat(quotes).hasSize(3);

        RfqDtos.CompareView compare = service.compare(TENANT, RFQ_ID, null);
        assertThat(compare.roundNo()).isEqualTo(2);
        assertThat(compare.rows()).hasSize(3);
        assertThat(compare.rows().get(0).quoteId()).isEqualTo(902L);
        assertThat(compare.rows().get(0).rank()).isEqualTo(1);
        assertThat(compare.rows().get(1).quoteId()).isEqualTo(901L);
        assertThat(compare.rows().get(1).rank()).isEqualTo(2);
        assertThat(compare.rows().get(2).quoteId()).isEqualTo(903L);
        assertThat(compare.rows().get(2).rank()).isNull();
    }

    @Test
    @DisplayName("get：不存在或跨租户 → RFQ_NOT_FOUND")
    void getRejectsMissing() {
        when(rfqMapper.selectById(RFQ_ID)).thenReturn(null);
        assertCode(() -> service.get(TENANT, RFQ_ID), ProcurementErrorCode.RFQ_NOT_FOUND);
        Rfq other = rfq("DRAFT", 1, null);
        other.setTenantId(2L);
        when(rfqMapper.selectById(RFQ_ID)).thenReturn(other);
        assertCode(() -> service.get(TENANT, RFQ_ID), ProcurementErrorCode.RFQ_NOT_FOUND);
    }

    // ==================== helpers ====================

    private ProcurementEvent capturedEvent() {
        ArgumentCaptor<ProcurementEvent> cap = ArgumentCaptor.forClass(ProcurementEvent.class);
        verify(eventBus).publish(cap.capture());
        return cap.getValue();
    }

    private static void assertCode(Runnable call, ProcurementErrorCode code) {
        assertThatThrownBy(call::run)
                .isInstanceOf(ProcurementException.class)
                .extracting("errorCode").isEqualTo(code);
    }

    private static RfqDtos.CreateRequest req(List<RfqDtos.ItemRequest> items, List<Long> suppliers) {
        return new RfqDtos.CreateRequest("测试询价", null, "CNY", null, "备注", items, suppliers);
    }

    private static RfqDtos.ItemRequest item(String sku, int qty) {
        return new RfqDtos.ItemRequest(sku, "物料-" + sku, new BigDecimal(qty), "EA");
    }

    private static RfqDtos.QuoteItemRequest price(String sku, String unitPrice) {
        return new RfqDtos.QuoteItemRequest(sku, new BigDecimal(unitPrice));
    }

    private static RfqDtos.SubmitQuoteRequest quoteReq(long supplierId, List<RfqDtos.QuoteItemRequest> items) {
        return new RfqDtos.SubmitQuoteRequest(supplierId, 7, LocalDate.now().plusDays(30), "报价", items);
    }

    private static Rfq rfq(String status, int round, LocalDateTime deadline) {
        Rfq r = new Rfq();
        r.setId(RFQ_ID);
        r.setTenantId(TENANT);
        r.setRfqNo("RFQ-20261226-0001");
        r.setTitle("测试询价");
        r.setCurrencyCode("CNY");
        r.setCurrentRound(round);
        r.setDeadline(deadline);
        r.setRfqStatus(status);
        return r;
    }

    private static RfqItem rfqItem(String sku, String qty) {
        RfqItem i = new RfqItem();
        i.setId(1L);
        i.setTenantId(TENANT);
        i.setRfqId(RFQ_ID);
        i.setSku(sku);
        i.setItemName("物料-" + sku);
        i.setQty(new BigDecimal(qty));
        i.setUom("EA");
        return i;
    }

    private static RfqQuoteItem quoteItem(String sku, String qty, String price, String amount) {
        RfqQuoteItem i = new RfqQuoteItem();
        i.setId(1L);
        i.setTenantId(TENANT);
        i.setQuoteId(900L);
        i.setSku(sku);
        i.setItemName("物料-" + sku);
        i.setQty(new BigDecimal(qty));
        i.setUnitPrice(new BigDecimal(price));
        i.setAmount(new BigDecimal(amount));
        i.setUom("EA");
        return i;
    }

    private static RfqQuote quote(long id, int round, long supplierId, String status, String total) {
        RfqQuote q = new RfqQuote();
        q.setId(id);
        q.setTenantId(TENANT);
        q.setRfqId(RFQ_ID);
        q.setRoundNo(round);
        q.setSupplierId(supplierId);
        q.setTotalAmount(new BigDecimal(total));
        q.setCurrencyCode("CNY");
        q.setQuoteStatus(status);
        q.setRevision(1);
        return q;
    }

    private static PurchaseSupplier supplier(long id, String status) {
        PurchaseSupplier s = new PurchaseSupplier();
        s.setId(id);
        s.setTenantId(TENANT);
        s.setSupplierNo("SUP-" + id);
        s.setName("供应商" + id);
        s.setSupplierStatus(status);
        return s;
    }
}
