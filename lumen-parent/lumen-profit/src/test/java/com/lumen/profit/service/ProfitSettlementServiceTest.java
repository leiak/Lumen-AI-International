package com.lumen.profit.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.EventBus;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.profit.ProfitErrorCode;
import com.lumen.profit.ProfitException;
import com.lumen.profit.dto.ProfitDtos;
import com.lumen.profit.entity.ProfitSettlement;
import com.lumen.profit.entity.ProfitSettlementLine;
import com.lumen.profit.entity.ProfitShareItem;
import com.lumen.profit.entity.ProfitSnapshot;
import com.lumen.profit.event.ProfitEvent;
import com.lumen.profit.mapper.ProfitSettlementLineMapper;
import com.lumen.profit.mapper.ProfitSettlementMapper;
import com.lumen.profit.mapper.ProfitShareItemMapper;
import com.lumen.profit.mapper.ProfitSnapshotMapper;
import com.lumen.profit.service.impl.ProfitSettlementServiceImpl;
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
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 4.63 分润结算单 / 对账 / 付款服务单测（Mockito）. */
@ExtendWith(MockitoExtension.class)
@DisplayName("ProfitSettlementService 分润结算单测")
class ProfitSettlementServiceTest {

    @Mock private ProfitSettlementMapper settlementMapper;
    @Mock private ProfitSettlementLineMapper lineMapper;
    @Mock private ProfitShareItemMapper shareItemMapper;
    @Mock private ProfitSnapshotMapper snapshotMapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private EventBus eventBus;

    @InjectMocks private ProfitSettlementServiceImpl service;

    @BeforeEach
    void setUp() {
        TenantContext.set(1L);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    // ------------------------------------------------------------------ fixtures

    private static ProfitSnapshot snapshot(Long id, String currency) {
        ProfitSnapshot s = new ProfitSnapshot();
        s.setId(id);
        s.setTenantId(1L);
        s.setSnapshotNo("PFT20270101-00" + id);
        s.setOrderId(10 + id);
        s.setStatus("COMPLETED");
        s.setCurrencyCode(currency);
        return s;
    }

    private static ProfitShareItem shareItem(Long id, Long snapshotId, String amount) {
        ProfitShareItem i = new ProfitShareItem();
        i.setId(id);
        i.setTenantId(1L);
        i.setSnapshotId(snapshotId);
        i.setRuleId(7L);
        i.setPartnerType("CARRIER");
        i.setPartnerId(3L);
        i.setShareBase(new BigDecimal("1000"));
        i.setShareRate(new BigDecimal("0.100000"));
        i.setShareAmount(new BigDecimal(amount));
        return i;
    }

    private static ProfitSettlement settlement(String status) {
        ProfitSettlement s = new ProfitSettlement();
        s.setId(600L);
        s.setTenantId(1L);
        s.setSettlementNo("STL20270101-0001");
        s.setPartnerType("CARRIER");
        s.setPartnerId(3L);
        s.setSnapshotCount(2);
        s.setShareTotal(new BigDecimal("350"));
        s.setCurrencyCode("CNY");
        s.setStatus(status);
        return s;
    }

    private void stubCreateHappyPath() {
        lenient().when(snapshotMapper.selectList(any())).thenReturn(List.of(
                snapshot(1L, "CNY"), snapshot(2L, "CNY")));
        lenient().when(shareItemMapper.selectList(any())).thenReturn(List.of(
                shareItem(11L, 1L, "150"), shareItem(12L, 2L, "200")));
        lenient().when(lineMapper.selectList(any())).thenReturn(List.of());
        lenient().when(numberGenerator.generate("PROFIT_SETTLEMENT")).thenReturn("STL20270101-0001");
        lenient().when(settlementMapper.insert(any(ProfitSettlement.class))).thenAnswer(inv -> {
            inv.getArgument(0, ProfitSettlement.class).setId(600L);
            return 1;
        });
    }

    private ProfitDtos.CreateSettlementRequest createReq() {
        ProfitDtos.CreateSettlementRequest req = new ProfitDtos.CreateSettlementRequest();
        req.setPartnerType("CARRIER");
        req.setPartnerId(3L);
        return req;
    }

    // ------------------------------------------------------------------ create

    @Test
    @DisplayName("create：聚合 COMPLETED 快照分润明细为 DRAFT 结算单，合计与快照数勾稽")
    void create_aggregatesShareItemsIntoDraft() {
        stubCreateHappyPath();

        ProfitDtos.SettlementVO vo = service.create(createReq(), 1L);

        assertThat(vo.getStatus()).isEqualTo("DRAFT");
        assertThat(vo.getSettlementNo()).isEqualTo("STL20270101-0001");
        assertThat(vo.getShareTotal()).isEqualByComparingTo("350");
        assertThat(vo.getSnapshotCount()).isEqualTo(2);
        assertThat(vo.getCurrencyCode()).isEqualTo("CNY");
        assertThat(vo.getLines()).hasSize(2);

        ArgumentCaptor<ProfitSettlement> cap = ArgumentCaptor.forClass(ProfitSettlement.class);
        verify(settlementMapper).insert(cap.capture());
        assertThat(cap.getValue().getStatus()).isEqualTo("DRAFT");
        assertThat(cap.getValue().getCreatedBy()).isEqualTo(1L);
        verify(lineMapper, times(2)).insert(any(ProfitSettlementLine.class));
        verify(eventBus).publish(any(DomainEvent.class));
    }

    @Test
    @DisplayName("create：排除已被未取消结算行占用的 share_item")
    void create_excludesAlreadySettledItems() {
        stubCreateHappyPath();
        ProfitSettlementLine occupied = new ProfitSettlementLine();
        occupied.setShareItemId(11L);
        when(lineMapper.selectList(any())).thenReturn(List.of(occupied));

        ProfitDtos.SettlementVO vo = service.create(createReq(), 1L);

        assertThat(vo.getLines()).hasSize(1);
        assertThat(vo.getLines().get(0).getShareItemId()).isEqualTo(12L);
        assertThat(vo.getShareTotal()).isEqualByComparingTo("200");
        assertThat(vo.getSnapshotCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("create：无 COMPLETED 快照 → 409 SETTLEMENT_EMPTY")
    void create_noCompletedSnapshotsRejected() {
        when(snapshotMapper.selectList(any())).thenReturn(List.of());

        assertThatThrownBy(() -> service.create(createReq(), 1L))
                .isInstanceOfSatisfying(ProfitException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo(ProfitErrorCode.SETTLEMENT_EMPTY));
    }

    @Test
    @DisplayName("create：明细全部已被结算 → 409 SETTLEMENT_EMPTY")
    void create_allSettledRejected() {
        when(snapshotMapper.selectList(any())).thenReturn(List.of(snapshot(1L, "CNY")));
        when(shareItemMapper.selectList(any())).thenReturn(List.of(shareItem(11L, 1L, "150")));
        ProfitSettlementLine occupied = new ProfitSettlementLine();
        occupied.setShareItemId(11L);
        when(lineMapper.selectList(any())).thenReturn(List.of(occupied));

        assertThatThrownBy(() -> service.create(createReq(), 1L))
                .isInstanceOfSatisfying(ProfitException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo(ProfitErrorCode.SETTLEMENT_EMPTY));
    }

    @Test
    @DisplayName("create：候选快照币种不一致 → 400 SETTLEMENT_CURRENCY_MIXED")
    void create_currencyMixedRejected() {
        when(snapshotMapper.selectList(any())).thenReturn(List.of(
                snapshot(1L, "CNY"), snapshot(2L, "USD")));
        when(shareItemMapper.selectList(any())).thenReturn(List.of(
                shareItem(11L, 1L, "150"), shareItem(12L, 2L, "200")));
        when(lineMapper.selectList(any())).thenReturn(List.of());

        assertThatThrownBy(() -> service.create(createReq(), 1L))
                .isInstanceOfSatisfying(ProfitException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo(ProfitErrorCode.SETTLEMENT_CURRENCY_MIXED));
    }

    @Test
    @DisplayName("create：partnerType/partnerId 非法 → 400 PARAM_INVALID")
    void create_invalidPartnerRejected() {
        ProfitDtos.CreateSettlementRequest badType = createReq();
        badType.setPartnerType("AGENT");
        assertThatThrownBy(() -> service.create(badType, 1L))
                .isInstanceOfSatisfying(ProfitException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo(ProfitErrorCode.PARAM_INVALID));

        ProfitDtos.CreateSettlementRequest badId = createReq();
        badId.setPartnerId(0L);
        assertThatThrownBy(() -> service.create(badId, 1L))
                .isInstanceOfSatisfying(ProfitException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo(ProfitErrorCode.PARAM_INVALID));
    }

    @Test
    @DisplayName("create：指定 snapshotIds 时过滤非本租户/非 COMPLETED 快照")
    void create_snapshotIdsFilterNonCompleted() {
        ProfitSnapshot pending = snapshot(1L, "CNY");
        pending.setStatus("PENDING");
        when(snapshotMapper.selectBatchIds(anyCollection())).thenReturn(List.of(pending));

        ProfitDtos.CreateSettlementRequest req = createReq();
        req.setSnapshotIds(List.of(1L));

        assertThatThrownBy(() -> service.create(req, 1L))
                .isInstanceOfSatisfying(ProfitException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo(ProfitErrorCode.SETTLEMENT_EMPTY));
    }

    @Test
    @DisplayName("create：SALES 合作方同样可聚合")
    void create_salesPartnerOk() {
        stubCreateHappyPath();
        ProfitDtos.CreateSettlementRequest req = createReq();
        req.setPartnerType("SALES");

        ProfitDtos.SettlementVO vo = service.create(req, 1L);
        assertThat(vo.getPartnerType()).isEqualTo("SALES");
    }

    // ------------------------------------------------------------------ confirm / pay / cancel

    @Test
    @DisplayName("confirm：DRAFT → CONFIRMED，记录确认人与时间")
    void confirm_fromDraft_recordsConfirmed() {
        ProfitSettlement s = settlement("DRAFT");
        when(settlementMapper.selectById(600L)).thenReturn(s);
        when(settlementMapper.update(any(ProfitSettlement.class), any())).thenReturn(1);

        ProfitDtos.SettlementVO vo = service.confirm(600L, 9L);

        assertThat(vo.getStatus()).isEqualTo("CONFIRMED");
        assertThat(vo.getConfirmedBy()).isEqualTo(9L);
        assertThat(vo.getConfirmedAt()).isNotNull();
        verify(eventBus).publish(any(DomainEvent.class));
    }

    @Test
    @DisplayName("confirm：PAID 状态 → 409 SETTLEMENT_STATE_INVALID")
    void confirm_fromPaidRejected() {
        when(settlementMapper.selectById(600L)).thenReturn(settlement("PAID"));

        assertThatThrownBy(() -> service.confirm(600L, 9L))
                .isInstanceOfSatisfying(ProfitException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo(ProfitErrorCode.SETTLEMENT_STATE_INVALID));
        verify(eventBus, never()).publish(any(DomainEvent.class));
    }

    @Test
    @DisplayName("confirm：条件更新 0 行（并发冲突）→ 409")
    void confirm_concurrentConflictRejected() {
        when(settlementMapper.selectById(600L)).thenReturn(settlement("DRAFT"));
        when(settlementMapper.update(any(ProfitSettlement.class), any())).thenReturn(0);

        assertThatThrownBy(() -> service.confirm(600L, 9L))
                .isInstanceOfSatisfying(ProfitException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo(ProfitErrorCode.SETTLEMENT_STATE_INVALID));
    }

    @Test
    @DisplayName("pay：paymentRef 必填")
    void pay_requiresPaymentRef() {
        when(settlementMapper.selectById(600L)).thenReturn(settlement("CONFIRMED"));

        ProfitDtos.PaySettlementRequest req = new ProfitDtos.PaySettlementRequest();
        req.setPaymentRef(" ");
        assertThatThrownBy(() -> service.pay(600L, req, 9L))
                .isInstanceOfSatisfying(ProfitException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo(ProfitErrorCode.PARAM_INVALID));
    }

    @Test
    @DisplayName("pay：CONFIRMED → PAID，记录凭证号与时间")
    void pay_fromConfirmed_recordsPayment() {
        ProfitSettlement s = settlement("CONFIRMED");
        when(settlementMapper.selectById(600L)).thenReturn(s);
        when(settlementMapper.update(any(ProfitSettlement.class), any())).thenReturn(1);

        ProfitDtos.PaySettlementRequest req = new ProfitDtos.PaySettlementRequest();
        req.setPaymentRef("BK-2027-0001");

        ProfitDtos.SettlementVO vo = service.pay(600L, req, 9L);

        assertThat(vo.getStatus()).isEqualTo("PAID");
        assertThat(vo.getPaymentRef()).isEqualTo("BK-2027-0001");
        assertThat(vo.getPaidAt()).isNotNull();
        verify(eventBus).publish(any(DomainEvent.class));
    }

    @Test
    @DisplayName("pay：DRAFT 状态 → 409")
    void pay_fromDraftRejected() {
        when(settlementMapper.selectById(600L)).thenReturn(settlement("DRAFT"));

        ProfitDtos.PaySettlementRequest req = new ProfitDtos.PaySettlementRequest();
        req.setPaymentRef("BK-1");
        assertThatThrownBy(() -> service.pay(600L, req, 9L))
                .isInstanceOfSatisfying(ProfitException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo(ProfitErrorCode.SETTLEMENT_STATE_INVALID));
    }

    @Test
    @DisplayName("cancel：DRAFT/CONFIRMED → CANCELLED，逻辑删明细行释放可重结算")
    void cancel_releasesLines() {
        ProfitSettlement s = settlement("CONFIRMED");
        when(settlementMapper.selectById(600L)).thenReturn(s);
        when(settlementMapper.update(any(ProfitSettlement.class), any())).thenReturn(1);

        ProfitDtos.CancelSettlementRequest req = new ProfitDtos.CancelSettlementRequest();
        req.setReason("金额有误");

        ProfitDtos.SettlementVO vo = service.cancel(600L, req, 9L);

        assertThat(vo.getStatus()).isEqualTo("CANCELLED");
        assertThat(vo.getCancelReason()).isEqualTo("金额有误");
        verify(lineMapper).delete(any());
        verify(eventBus).publish(any(DomainEvent.class));
    }

    @Test
    @DisplayName("cancel：PAID 不可取消 → 409")
    void cancel_fromPaidRejected() {
        when(settlementMapper.selectById(600L)).thenReturn(settlement("PAID"));

        ProfitDtos.CancelSettlementRequest req = new ProfitDtos.CancelSettlementRequest();
        req.setReason("x");
        assertThatThrownBy(() -> service.cancel(600L, req, 9L))
                .isInstanceOfSatisfying(ProfitException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo(ProfitErrorCode.SETTLEMENT_STATE_INVALID));
        verify(lineMapper, never()).delete(any());
    }

    @Test
    @DisplayName("cancel：reason 必填 → 400")
    void cancel_requiresReason() {
        when(settlementMapper.selectById(600L)).thenReturn(settlement("DRAFT"));

        ProfitDtos.CancelSettlementRequest req = new ProfitDtos.CancelSettlementRequest();
        req.setReason(null);
        assertThatThrownBy(() -> service.cancel(600L, req, 9L))
                .isInstanceOfSatisfying(ProfitException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo(ProfitErrorCode.PARAM_INVALID));
    }

    // ------------------------------------------------------------------ query

    @Test
    @DisplayName("page：状态/合作方/关键词过滤并映射 VO")
    void page_filtersAndMaps() {
        Page<ProfitSettlement> p = new Page<>(1, 20);
        p.setRecords(List.of(settlement("DRAFT")));
        p.setTotal(1);
        when(settlementMapper.selectPage(any(Page.class), any())).thenReturn(p);

        ProfitDtos.SettlementVO vo = service.page(1, 20, "DRAFT", "CARRIER", "STL").getRecords().get(0);

        assertThat(vo.getSettlementNo()).isEqualTo("STL20270101-0001");
        assertThat(vo.getPartnerType()).isEqualTo("CARRIER");
        assertThat(vo.getLines()).isNull();
    }

    @Test
    @DisplayName("getDetail：含明细行（按 id 升序）")
    void getDetail_includesLines() {
        when(settlementMapper.selectById(600L)).thenReturn(settlement("DRAFT"));
        ProfitSettlementLine line = new ProfitSettlementLine();
        line.setId(1L);
        line.setShareItemId(11L);
        line.setSettlementId(600L);
        line.setSnapshotId(1L);
        line.setOrderId(11L);
        line.setSnapshotNo("PFT20270101-0001");
        line.setRuleId(7L);
        line.setPartnerType("CARRIER");
        line.setPartnerId(3L);
        line.setShareBase(new BigDecimal("1000"));
        line.setShareRate(new BigDecimal("0.100000"));
        line.setShareAmount(new BigDecimal("150"));
        line.setCurrencyCode("CNY");
        when(lineMapper.selectList(any())).thenReturn(List.of(line));

        ProfitDtos.SettlementVO vo = service.getDetail(600L);

        assertThat(vo.getLines()).hasSize(1);
        assertThat(vo.getLines().get(0).getShareItemId()).isEqualTo(11L);
        assertThat(vo.getLines().get(0).getSnapshotNo()).isEqualTo("PFT20270101-0001");
    }

    @Test
    @DisplayName("getDetail：不存在或跨租户 → 404 SETTLEMENT_NOT_FOUND")
    void getDetail_missingRejected() {
        when(settlementMapper.selectById(999L)).thenReturn(null);

        assertThatThrownBy(() -> service.getDetail(999L))
                .isInstanceOfSatisfying(ProfitException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo(ProfitErrorCode.SETTLEMENT_NOT_FOUND));

        ProfitSettlement otherTenant = settlement("DRAFT");
        otherTenant.setTenantId(2L);
        when(settlementMapper.selectById(600L)).thenReturn(otherTenant);
        assertThatThrownBy(() -> service.getDetail(600L))
                .isInstanceOfSatisfying(ProfitException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo(ProfitErrorCode.SETTLEMENT_NOT_FOUND));
    }

    @Test
    @DisplayName("事件：created 事件聚合类型为 PROFIT_SETTLEMENT 且键正确")
    void create_publishesSettlementCreatedEvent() {
        stubCreateHappyPath();
        ArgumentCaptor<DomainEvent> ev = ArgumentCaptor.forClass(DomainEvent.class);

        service.create(createReq(), 1L);

        verify(eventBus).publish(ev.capture());
        assertThat(ev.getValue().eventType()).isEqualTo(ProfitEvent.SETTLEMENT_CREATED);
        assertThat(ev.getValue().aggregateType()).isEqualTo("PROFIT_SETTLEMENT");
        assertThat(ev.getValue().aggregateId()).isEqualTo("600");
    }

    @Test
    @DisplayName("LocalDateTime 不可变：确认/付款时间由服务端生成")
    void confirmAndPayTimestampsGeneratedServerSide() {
        ProfitSettlement s = settlement("CONFIRMED");
        when(settlementMapper.selectById(600L)).thenReturn(s);
        when(settlementMapper.update(any(ProfitSettlement.class), any())).thenReturn(1);

        LocalDateTime before = LocalDateTime.now();
        ProfitDtos.PaySettlementRequest req = new ProfitDtos.PaySettlementRequest();
        req.setPaymentRef("BK-2");
        ProfitDtos.SettlementVO vo = service.pay(600L, req, 9L);
        LocalDateTime after = LocalDateTime.now();

        assertThat(vo.getPaidAt()).isAfterOrEqualTo(before);
        assertThat(vo.getPaidAt()).isBeforeOrEqualTo(after);
    }
}
