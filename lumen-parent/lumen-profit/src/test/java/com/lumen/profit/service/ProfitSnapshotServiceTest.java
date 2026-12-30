package com.lumen.profit.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lumen.common.api.PageResult;
import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.EventBus;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.profit.ProfitErrorCode;
import com.lumen.profit.ProfitException;
import com.lumen.profit.dto.ProfitDtos;
import com.lumen.profit.entity.OrderCostItem;
import com.lumen.profit.entity.ProfitAllocationItem;
import com.lumen.profit.entity.ProfitOrderRow;
import com.lumen.profit.entity.ProfitSegmentRow;
import com.lumen.profit.entity.ProfitShareItem;
import com.lumen.profit.entity.ProfitShareRule;
import com.lumen.profit.entity.ProfitSnapshot;
import com.lumen.profit.event.ProfitEvent;
import com.lumen.profit.mapper.OrderCostItemMapper;
import com.lumen.profit.mapper.ProfitAllocationItemMapper;
import com.lumen.profit.mapper.ProfitShareItemMapper;
import com.lumen.profit.mapper.ProfitShareRuleMapper;
import com.lumen.profit.mapper.ProfitSnapshotMapper;
import com.lumen.profit.mapper.ProfitViewMapper;
import com.lumen.profit.service.impl.ProfitSnapshotServiceImpl;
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
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 4.56 利润快照 / 成本分摊 / 分润服务单测（Mockito）. */
@ExtendWith(MockitoExtension.class)
@DisplayName("ProfitSnapshotService 利润快照单测")
class ProfitSnapshotServiceTest {

    @Mock private ProfitSnapshotMapper snapshotMapper;
    @Mock private ProfitAllocationItemMapper allocMapper;
    @Mock private ProfitShareItemMapper shareItemMapper;
    @Mock private ProfitShareRuleMapper ruleMapper;
    @Mock private OrderCostItemMapper costMapper;
    @Mock private ProfitViewMapper viewMapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private EventBus eventBus;

    @InjectMocks private ProfitSnapshotServiceImpl service;

    @BeforeEach
    void setUp() {
        TenantContext.set(1L);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    // ------------------------------------------------------------------ fixtures

    private static ProfitOrderRow order() {
        ProfitOrderRow o = new ProfitOrderRow();
        o.setId(8001L);
        o.setSalesId(77L);
        o.setSettlementCurrency("CNY");
        o.setLockedExchangeRate(new BigDecimal("7.100000"));
        return o;
    }

    private static ProfitSegmentRow seg(long id, String label, String mode, Long carrierId) {
        ProfitSegmentRow s = new ProfitSegmentRow();
        s.setId(id);
        s.setSegmentNo((int) (id - 9000));
        s.setSegmentNoLabel(label);
        s.setSegmentMode(mode);
        s.setCarrierId(carrierId);
        s.setSegmentStatus("PENDING");
        return s;
    }

    private static ProfitSnapshot snapshot(long id, String status, String basis, String basisDetail) {
        ProfitSnapshot s = new ProfitSnapshot();
        s.setId(id);
        s.setTenantId(1L);
        s.setSnapshotNo("PFT20261230-0001");
        s.setOrderId(8001L);
        s.setSnapshotVersion(1);
        s.setBasis(basis);
        s.setStatus(status);
        s.setRevenueAmount(new BigDecimal("0.0000"));
        s.setCostAmount(new BigDecimal("0.0000"));
        s.setGrossProfit(new BigDecimal("0.0000"));
        s.setGrossMarginPct(new BigDecimal("0.0000"));
        s.setShareTotal(new BigDecimal("0.0000"));
        s.setCurrencyCode("CNY");
        s.setFxRate(new BigDecimal("1.000000"));
        s.setBasisDetail(basisDetail);
        return s;
    }

    private static OrderCostItem cost(long id, Long segmentId, String baseAmount) {
        OrderCostItem c = new OrderCostItem();
        c.setId(id);
        c.setTenantId(1L);
        c.setCostNo("CST20261230-000" + id);
        c.setOrderId(8001L);
        c.setSegmentId(segmentId);
        c.setCostType("FREIGHT");
        c.setAmount(new BigDecimal(baseAmount));
        c.setCurrencyCode("CNY");
        c.setExchangeRate(new BigDecimal("1.000000"));
        c.setBaseAmount(new BigDecimal(baseAmount));
        return c;
    }

    private static ProfitShareRule rule(long id, String type, long partnerId, String rate) {
        ProfitShareRule r = new ProfitShareRule();
        r.setId(id);
        r.setTenantId(1L);
        r.setRuleName("规则" + id);
        r.setPartnerType(type);
        r.setPartnerId(partnerId);
        r.setShareRate(new BigDecimal(rate));
        r.setStatus("ACTIVE");
        return r;
    }

    private static ProfitDtos.CreateSnapshotRequest req(String basis) {
        ProfitDtos.CreateSnapshotRequest q = new ProfitDtos.CreateSnapshotRequest();
        q.setOrderId(8001L);
        q.setBasis(basis);
        return q;
    }

    private static ProfitDtos.ShareWeight sw(long segmentId, String weight) {
        ProfitDtos.ShareWeight w = new ProfitDtos.ShareWeight();
        w.setSegmentId(segmentId);
        w.setWeight(new BigDecimal(weight));
        return w;
    }

    private static void assertProfitError(Runnable action, ProfitErrorCode expected) {
        assertThatThrownBy(action::run)
                .isInstanceOf(ProfitException.class)
                .satisfies(e -> assertThat(((ProfitException) e).getErrorCode()).isEqualTo(expected));
    }

    // ------------------------------------------------------------------ create

    @Test
    @DisplayName("创建 EQUAL：版本=已有+1、PFT 单号、PENDING、币种/汇率取委托单、无明细")
    void createEqualPersistsPendingVersion() {
        when(viewMapper.selectOrder(1L, 8001L)).thenReturn(order());
        when(viewMapper.selectSegments(1L, 8001L)).thenReturn(List.of(
                seg(9001L, "SEG-A", "SEA", 501L), seg(9002L, "SEG-B", "AIR", 502L)));
        when(snapshotMapper.selectCount(any())).thenReturn(2L);
        when(numberGenerator.generate("PROFIT_SNAPSHOT")).thenReturn("PFT20261230-0003");
        when(snapshotMapper.insert(any(ProfitSnapshot.class))).thenAnswer(inv -> {
            ProfitSnapshot s = inv.getArgument(0);
            s.setId(9503L);
            return 1;
        });
        ProfitDtos.CreateSnapshotRequest q = req("EQUAL");
        q.setRemark("v3");

        ProfitDtos.SnapshotVO vo = service.create(q);

        assertThat(vo.getId()).isEqualTo(9503L);
        assertThat(vo.getSnapshotNo()).isEqualTo("PFT20261230-0003");
        assertThat(vo.getSnapshotVersion()).isEqualTo(3);
        assertThat(vo.getStatus()).isEqualTo("PENDING");
        assertThat(vo.getBasis()).isEqualTo("EQUAL");
        assertThat(vo.getBasisDetail()).isNull();
        assertThat(vo.getCurrencyCode()).isEqualTo("CNY");
        assertThat(vo.getFxRate()).isEqualByComparingTo("7.1");
        assertThat(vo.getGrossProfit()).isEqualByComparingTo("0");
        assertThat(vo.getRetainedProfit()).isEqualByComparingTo("0");
        assertThat(vo.getAllocationItems()).isEmpty();
        assertThat(vo.getShareItems()).isEmpty();

        ArgumentCaptor<ProfitSnapshot> saved = ArgumentCaptor.forClass(ProfitSnapshot.class);
        verify(snapshotMapper).insert(saved.capture());
        assertThat(saved.getValue().getTenantId()).isEqualTo(1L);
        assertThat(saved.getValue().getOrderId()).isEqualTo(8001L);
        assertThat(saved.getValue().getRemark()).isEqualTo("v3");
    }

    @Test
    @DisplayName("创建 CUSTOM：权重按段 id 升序规范化为 basis_detail")
    void createCustomNormalizesBasisDetail() {
        when(viewMapper.selectOrder(1L, 8001L)).thenReturn(order());
        when(viewMapper.selectSegments(1L, 8001L)).thenReturn(List.of(
                seg(9001L, "SEG-A", "SEA", 501L), seg(9002L, "SEG-B", "AIR", 502L)));
        when(snapshotMapper.selectCount(any())).thenReturn(0L);
        when(numberGenerator.generate("PROFIT_SNAPSHOT")).thenReturn("PFT20261230-0001");
        when(snapshotMapper.insert(any(ProfitSnapshot.class))).thenAnswer(inv -> 1);
        ProfitDtos.CreateSnapshotRequest q = req("CUSTOM");
        q.setShares(List.of(sw(9002L, "0.4"), sw(9001L, "0.6")));

        ProfitDtos.SnapshotVO vo = service.create(q);

        assertThat(vo.getSnapshotVersion()).isEqualTo(1);
        assertThat(vo.getBasisDetail()).isEqualTo("9001=0.6000,9002=0.4000");
    }

    @Test
    @DisplayName("创建 CUSTOM 权重非法：缺失/重复/未知段/过小权重")
    void createCustomRejectsInvalidShares() {
        lenient().when(viewMapper.selectOrder(1L, 8001L)).thenReturn(order());
        lenient().when(viewMapper.selectSegments(1L, 8001L)).thenReturn(List.of(
                seg(9001L, "SEG-A", "SEA", 501L), seg(9002L, "SEG-B", "AIR", 502L)));

        ProfitDtos.CreateSnapshotRequest noShares = req("CUSTOM");
        assertProfitError(() -> service.create(noShares), ProfitErrorCode.PARAM_INVALID);

        ProfitDtos.CreateSnapshotRequest missing = req("CUSTOM");
        missing.setShares(List.of(sw(9001L, "0.6")));
        assertProfitError(() -> service.create(missing), ProfitErrorCode.PARAM_INVALID);

        ProfitDtos.CreateSnapshotRequest dup = req("CUSTOM");
        dup.setShares(List.of(sw(9001L, "0.6"), sw(9001L, "0.4"), sw(9002L, "0.5")));
        assertProfitError(() -> service.create(dup), ProfitErrorCode.PARAM_INVALID);

        ProfitDtos.CreateSnapshotRequest unknown = req("CUSTOM");
        unknown.setShares(List.of(sw(9001L, "0.5"), sw(9002L, "0.5"), sw(9999L, "0.5")));
        assertProfitError(() -> service.create(unknown), ProfitErrorCode.SEGMENT_NOT_FOUND);

        ProfitDtos.CreateSnapshotRequest tooSmall = req("CUSTOM");
        tooSmall.setShares(List.of(sw(9001L, "0.00001"), sw(9002L, "0.5")));
        assertProfitError(() -> service.create(tooSmall), ProfitErrorCode.PARAM_INVALID);

        verify(snapshotMapper, never()).insert(any(ProfitSnapshot.class));
    }

    @Test
    @DisplayName("创建：未知委托单 → ORDER_NOT_FOUND；无可用段 → NO_SEGMENTS；非法基线 → PARAM_INVALID")
    void createRejectsUnknownOrderNoSegmentsAndBadBasis() {
        when(viewMapper.selectOrder(1L, 8001L)).thenReturn(null);
        assertProfitError(() -> service.create(req("EQUAL")), ProfitErrorCode.ORDER_NOT_FOUND);

        ProfitDtos.CreateSnapshotRequest badBasis = req("WEIGHT");
        assertProfitError(() -> service.create(badBasis), ProfitErrorCode.PARAM_INVALID);

        when(viewMapper.selectOrder(1L, 8001L)).thenReturn(order());
        when(viewMapper.selectSegments(1L, 8001L)).thenReturn(List.of());
        assertProfitError(() -> service.create(req("EQUAL")), ProfitErrorCode.NO_SEGMENTS);
        verify(snapshotMapper, never()).insert(any(ProfitSnapshot.class));
    }

    // ------------------------------------------------------------------ compute

    @Test
    @DisplayName("核算 EQUAL 成功：直接/公共成本分摊、段毛利、分润匹配 SALES/CARRIER、两次事件")
    void computeEqualAllocatesAndShares() {
        ProfitSnapshot snap = snapshot(9501L, "PENDING", "EQUAL", null);
        when(snapshotMapper.selectById(9501L)).thenReturn(snap);
        when(viewMapper.selectOrder(1L, 8001L)).thenReturn(order());
        when(viewMapper.selectSegments(1L, 8001L)).thenReturn(List.of(
                seg(9001L, "SEG-A", "SEA", 501L), seg(9002L, "SEG-B", "AIR", 502L)));
        when(viewMapper.sumReceivable(1L, 8001L)).thenReturn(new BigDecimal("1000.00"));
        when(costMapper.selectList(any())).thenReturn(List.of(
                cost(601L, 9001L, "100.0000"), cost(602L, null, "200.0000"), cost(603L, null, "100.0000")));
        when(ruleMapper.selectList(any())).thenReturn(List.of(
                rule(71L, "SALES", 77L, "0.10"),
                rule(72L, "CARRIER", 501L, "0.20"),
                rule(73L, "CARRIER", 599L, "0.30"),
                rule(74L, "SALES", 88L, "0.50")));

        ProfitDtos.SnapshotVO vo = service.compute(9501L);

        assertThat(vo.getStatus()).isEqualTo("COMPLETED");
        assertThat(vo.getFailReason()).isNull();
        assertThat(vo.getComputedAt()).isNotNull();
        assertThat(vo.getRevenueAmount()).isEqualByComparingTo("1000.0000");
        assertThat(vo.getCostAmount()).isEqualByComparingTo("400.0000");
        assertThat(vo.getGrossProfit()).isEqualByComparingTo("600.0000");
        assertThat(vo.getGrossMarginPct()).isEqualByComparingTo("60.0000");
        assertThat(vo.getShareTotal()).isEqualByComparingTo("180.0000");
        assertThat(vo.getRetainedProfit()).isEqualByComparingTo("420.0000");
        assertThat(vo.getFxRate()).isEqualByComparingTo("7.1");

        assertThat(vo.getAllocationItems()).hasSize(2);
        ProfitDtos.AllocationItemVO a1 = vo.getAllocationItems().get(0);
        assertThat(a1.getSegmentId()).isEqualTo(9001L);
        assertThat(a1.getSegmentNoLabel()).isEqualTo("SEG-A");
        assertThat(a1.getSegmentMode()).isEqualTo("SEA");
        assertThat(a1.getBasisValue()).isEqualByComparingTo("1.0000");
        assertThat(a1.getRatio()).isEqualByComparingTo("0.500000");
        assertThat(a1.getRevenueAllocated()).isEqualByComparingTo("500.0000");
        assertThat(a1.getDirectCost()).isEqualByComparingTo("100.0000");
        assertThat(a1.getSharedCost()).isEqualByComparingTo("150.0000");
        assertThat(a1.getCostAllocated()).isEqualByComparingTo("250.0000");
        assertThat(a1.getGrossProfit()).isEqualByComparingTo("250.0000");
        ProfitDtos.AllocationItemVO a2 = vo.getAllocationItems().get(1);
        assertThat(a2.getSegmentId()).isEqualTo(9002L);
        assertThat(a2.getDirectCost()).isEqualByComparingTo("0.0000");
        assertThat(a2.getSharedCost()).isEqualByComparingTo("150.0000");
        assertThat(a2.getCostAllocated()).isEqualByComparingTo("150.0000");
        assertThat(a2.getGrossProfit()).isEqualByComparingTo("350.0000");

        assertThat(vo.getShareItems()).hasSize(2);
        ProfitDtos.ShareItemVO s1 = vo.getShareItems().get(0);
        assertThat(s1.getRuleId()).isEqualTo(71L);
        assertThat(s1.getPartnerType()).isEqualTo("SALES");
        assertThat(s1.getPartnerId()).isEqualTo(77L);
        assertThat(s1.getShareBase()).isEqualByComparingTo("600.0000");
        assertThat(s1.getShareRate()).isEqualByComparingTo("0.10");
        assertThat(s1.getShareAmount()).isEqualByComparingTo("60.0000");
        ProfitDtos.ShareItemVO s2 = vo.getShareItems().get(1);
        assertThat(s2.getRuleId()).isEqualTo(72L);
        assertThat(s2.getPartnerId()).isEqualTo(501L);
        assertThat(s2.getShareAmount()).isEqualByComparingTo("120.0000");

        verify(allocMapper, times(2)).insert(any(ProfitAllocationItem.class));
        verify(shareItemMapper, times(2)).insert(any(ProfitShareItem.class));
        verify(snapshotMapper, times(2)).updateById(any(ProfitSnapshot.class));

        ArgumentCaptor<DomainEvent> ev = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus, times(2)).publish(ev.capture());
        ProfitEvent.Completed completed = (ProfitEvent.Completed) ev.getAllValues().get(0);
        assertThat(completed.eventType()).isEqualTo("profit.snapshot.completed");
        assertThat(completed.getSnapshotId()).isEqualTo(9501L);
        assertThat(completed.getOrderId()).isEqualTo(8001L);
        assertThat(completed.getItemCount()).isEqualTo(2);
        assertThat(completed.getRevenueAmount()).isEqualByComparingTo("1000.0000");
        assertThat(completed.getCostAmount()).isEqualByComparingTo("400.0000");
        assertThat(completed.getGrossProfit()).isEqualByComparingTo("600.0000");
        assertThat(completed.getShareTotal()).isEqualByComparingTo("180.0000");
        ProfitEvent.Shared shared = (ProfitEvent.Shared) ev.getAllValues().get(1);
        assertThat(shared.eventType()).isEqualTo("profit.shared");
        assertThat(shared.getShareTotal()).isEqualByComparingTo("180.0000");
        assertThat(shared.getShareCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("核算：三段均分 1000 → 333.3334/333.3333/333.3333（最大余数法），无成本/分润只发 completed")
    void computeThreeWayRoundingAndNoShares() {
        ProfitSnapshot snap = snapshot(9501L, "PENDING", "EQUAL", null);
        when(snapshotMapper.selectById(9501L)).thenReturn(snap);
        when(viewMapper.selectOrder(1L, 8001L)).thenReturn(order());
        when(viewMapper.selectSegments(1L, 8001L)).thenReturn(List.of(
                seg(9001L, "SEG-A", "SEA", null),
                seg(9002L, "SEG-B", "RAIL", null),
                seg(9003L, "SEG-C", "TRUCK", null)));
        when(viewMapper.sumReceivable(1L, 8001L)).thenReturn(new BigDecimal("1000.00"));
        when(costMapper.selectList(any())).thenReturn(List.of());
        when(ruleMapper.selectList(any())).thenReturn(List.of());

        ProfitDtos.SnapshotVO vo = service.compute(9501L);

        assertThat(vo.getStatus()).isEqualTo("COMPLETED");
        assertThat(vo.getAllocationItems()).extracting(ProfitDtos.AllocationItemVO::getRevenueAllocated)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("333.3334"), new BigDecimal("333.3333"), new BigDecimal("333.3333"));
        assertThat(vo.getAllocationItems().get(0).getRatio()).isEqualByComparingTo("0.333333");
        assertThat(vo.getGrossProfit()).isEqualByComparingTo("1000.0000");
        assertThat(vo.getGrossMarginPct()).isEqualByComparingTo("100.0000");
        assertThat(vo.getShareTotal()).isEqualByComparingTo("0");
        assertThat(vo.getRetainedProfit()).isEqualByComparingTo("1000.0000");
        assertThat(vo.getShareItems()).isEmpty();

        ArgumentCaptor<DomainEvent> ev = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus).publish(ev.capture());
        assertThat(ev.getValue()).isInstanceOf(ProfitEvent.Completed.class);
    }

    @Test
    @DisplayName("核算亏损：毛利/毛利率为负，share_base=0 → 分润 0、share_total=0 且不发 shared")
    void computeLossProducesZeroShares() {
        ProfitSnapshot snap = snapshot(9501L, "PENDING", "EQUAL", null);
        when(snapshotMapper.selectById(9501L)).thenReturn(snap);
        when(viewMapper.selectOrder(1L, 8001L)).thenReturn(order());
        when(viewMapper.selectSegments(1L, 8001L)).thenReturn(List.of(
                seg(9001L, "SEG-A", "SEA", 501L), seg(9002L, "SEG-B", "AIR", 502L)));
        when(viewMapper.sumReceivable(1L, 8001L)).thenReturn(new BigDecimal("100.00"));
        when(costMapper.selectList(any())).thenReturn(List.of(cost(601L, null, "300.0000")));
        when(ruleMapper.selectList(any())).thenReturn(List.of(rule(71L, "SALES", 77L, "0.10")));

        ProfitDtos.SnapshotVO vo = service.compute(9501L);

        assertThat(vo.getStatus()).isEqualTo("COMPLETED");
        assertThat(vo.getGrossProfit()).isEqualByComparingTo("-200.0000");
        assertThat(vo.getGrossMarginPct()).isEqualByComparingTo("-200.0000");
        assertThat(vo.getShareTotal()).isEqualByComparingTo("0");
        assertThat(vo.getRetainedProfit()).isEqualByComparingTo("-200.0000");
        assertThat(vo.getShareItems()).hasSize(1);
        assertThat(vo.getShareItems().get(0).getShareBase()).isEqualByComparingTo("0");
        assertThat(vo.getShareItems().get(0).getShareAmount()).isEqualByComparingTo("0");

        verify(shareItemMapper).insert(any(ProfitShareItem.class));
        ArgumentCaptor<DomainEvent> ev = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus).publish(ev.capture());
        assertThat(ev.getValue()).isInstanceOf(ProfitEvent.Completed.class);
    }

    @Test
    @DisplayName("核算 CUSTOM：使用快照 basis_detail 权重 3:1 → 300/100 与 ratio 0.75/0.25")
    void computeCustomUsesStoredWeights() {
        ProfitSnapshot snap = snapshot(9501L, "PENDING", "CUSTOM", "9001=3.0000,9002=1.0000");
        when(snapshotMapper.selectById(9501L)).thenReturn(snap);
        when(viewMapper.selectOrder(1L, 8001L)).thenReturn(order());
        when(viewMapper.selectSegments(1L, 8001L)).thenReturn(List.of(
                seg(9001L, "SEG-A", "SEA", 501L), seg(9002L, "SEG-B", "AIR", 502L)));
        when(viewMapper.sumReceivable(1L, 8001L)).thenReturn(new BigDecimal("400.00"));
        when(costMapper.selectList(any())).thenReturn(List.of());
        when(ruleMapper.selectList(any())).thenReturn(List.of());

        ProfitDtos.SnapshotVO vo = service.compute(9501L);

        assertThat(vo.getStatus()).isEqualTo("COMPLETED");
        ProfitDtos.AllocationItemVO a1 = vo.getAllocationItems().get(0);
        ProfitDtos.AllocationItemVO a2 = vo.getAllocationItems().get(1);
        assertThat(a1.getBasisValue()).isEqualByComparingTo("3.0000");
        assertThat(a1.getRatio()).isEqualByComparingTo("0.750000");
        assertThat(a1.getRevenueAllocated()).isEqualByComparingTo("300.0000");
        assertThat(a1.getGrossProfit()).isEqualByComparingTo("300.0000");
        assertThat(a2.getBasisValue()).isEqualByComparingTo("1.0000");
        assertThat(a2.getRatio()).isEqualByComparingTo("0.250000");
        assertThat(a2.getRevenueAllocated()).isEqualByComparingTo("100.0000");
        assertThat(vo.getGrossProfit()).isEqualByComparingTo("400.0000");
        assertThat(vo.getGrossMarginPct()).isEqualByComparingTo("100.0000");
    }

    @Test
    @DisplayName("核算失败：无可用分摊段 → FAILED + fail_reason + 清明细 + failed 事件（不抛异常）")
    void computeNoSegmentsFailsGracefully() {
        ProfitSnapshot snap = snapshot(9501L, "PENDING", "EQUAL", null);
        when(snapshotMapper.selectById(9501L)).thenReturn(snap);
        when(viewMapper.selectOrder(1L, 8001L)).thenReturn(order());
        when(viewMapper.selectSegments(1L, 8001L)).thenReturn(List.of());

        ProfitDtos.SnapshotVO vo = service.compute(9501L);

        assertThat(vo.getStatus()).isEqualTo("FAILED");
        assertThat(vo.getFailReason()).isEqualTo("无可用分摊段");
        assertThat(vo.getComputedAt()).isNotNull();
        assertThat(vo.getAllocationItems()).isEmpty();
        assertThat(vo.getShareItems()).isEmpty();

        verify(allocMapper).delete(any());
        verify(shareItemMapper).delete(any());
        verify(snapshotMapper, times(2)).updateById(any(ProfitSnapshot.class));
        ArgumentCaptor<DomainEvent> ev = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus).publish(ev.capture());
        ProfitEvent.Failed failed = (ProfitEvent.Failed) ev.getValue();
        assertThat(failed.eventType()).isEqualTo("profit.snapshot.failed");
        assertThat(failed.getSnapshotId()).isEqualTo(9501L);
        assertThat(failed.getOrderId()).isEqualTo(8001L);
        assertThat(failed.getFailReason()).isEqualTo("无可用分摊段");
    }

    @Test
    @DisplayName("核算失败：CUSTOM 权重缺失 → FAILED（不插入分摊明细）")
    void computeCustomMissingWeightFails() {
        ProfitSnapshot snap = snapshot(9502L, "PENDING", "CUSTOM", "9001=3.0000");
        when(snapshotMapper.selectById(9502L)).thenReturn(snap);
        when(viewMapper.selectOrder(1L, 8001L)).thenReturn(order());
        when(viewMapper.selectSegments(1L, 8001L)).thenReturn(List.of(
                seg(9001L, "SEG-A", "SEA", 501L), seg(9002L, "SEG-B", "AIR", 502L)));

        ProfitDtos.SnapshotVO vo = service.compute(9502L);

        assertThat(vo.getStatus()).isEqualTo("FAILED");
        assertThat(vo.getFailReason()).contains("自定义分摊权重缺失").contains("9002");
        verify(allocMapper, never()).insert(any(ProfitAllocationItem.class));
        verify(shareItemMapper, never()).insert(any(ProfitShareItem.class));
        verify(eventBus).publish(any(ProfitEvent.Failed.class));
    }

    @Test
    @DisplayName("核算失败：成本项关联段不存在/已取消 → FAILED，不插入分摊明细")
    void computeCostOnUnknownSegmentFails() {
        ProfitSnapshot snap = snapshot(9503L, "PENDING", "EQUAL", null);
        when(snapshotMapper.selectById(9503L)).thenReturn(snap);
        when(viewMapper.selectOrder(1L, 8001L)).thenReturn(order());
        when(viewMapper.selectSegments(1L, 8001L)).thenReturn(List.of(
                seg(9001L, "SEG-A", "SEA", 501L), seg(9002L, "SEG-B", "AIR", 502L)));
        when(viewMapper.sumReceivable(1L, 8001L)).thenReturn(new BigDecimal("1000.00"));
        when(costMapper.selectList(any())).thenReturn(List.of(cost(601L, 9999L, "10.0000")));

        ProfitDtos.SnapshotVO vo = service.compute(9503L);

        assertThat(vo.getStatus()).isEqualTo("FAILED");
        assertThat(vo.getFailReason()).contains("成本项关联段不存在或已取消");
        verify(allocMapper, never()).insert(any(ProfitAllocationItem.class));
        verify(eventBus).publish(any(ProfitEvent.Failed.class));
    }

    @Test
    @DisplayName("核算失败：匹配规则分润比例合计 > 100% → FAILED，清明细，不再落分润")
    void computeShareRateExceededFails() {
        ProfitSnapshot snap = snapshot(9504L, "PENDING", "EQUAL", null);
        when(snapshotMapper.selectById(9504L)).thenReturn(snap);
        when(viewMapper.selectOrder(1L, 8001L)).thenReturn(order());
        when(viewMapper.selectSegments(1L, 8001L)).thenReturn(List.of(
                seg(9001L, "SEG-A", "SEA", 501L), seg(9002L, "SEG-B", "AIR", 502L)));
        when(viewMapper.sumReceivable(1L, 8001L)).thenReturn(new BigDecimal("1000.00"));
        when(costMapper.selectList(any())).thenReturn(List.of());
        when(ruleMapper.selectList(any())).thenReturn(List.of(
                rule(71L, "SALES", 77L, "0.60"),
                rule(72L, "CARRIER", 501L, "0.50")));

        ProfitDtos.SnapshotVO vo = service.compute(9504L);

        assertThat(vo.getStatus()).isEqualTo("FAILED");
        assertThat(vo.getFailReason()).isEqualTo("分润比例合计超过 100%");
        verify(allocMapper, times(2)).insert(any(ProfitAllocationItem.class));
        verify(allocMapper).delete(any());
        verify(shareItemMapper, never()).insert(any(ProfitShareItem.class));
        verify(shareItemMapper).delete(any());
        verify(eventBus).publish(any(ProfitEvent.Failed.class));
        verify(eventBus, never()).publish(any(ProfitEvent.Completed.class));
    }

    @Test
    @DisplayName("核算失败：异常信息超长截断到 255")
    void computeTruncatesLongFailReason() {
        ProfitSnapshot snap = snapshot(9505L, "PENDING", "EQUAL", null);
        when(snapshotMapper.selectById(9505L)).thenReturn(snap);
        when(viewMapper.selectOrder(1L, 8001L)).thenReturn(order());
        when(viewMapper.selectSegments(1L, 8001L)).thenReturn(List.of(
                seg(9001L, "SEG-A", "SEA", 501L)));
        when(viewMapper.sumReceivable(eq(1L), eq(8001L)))
                .thenThrow(new RuntimeException("x".repeat(300)));

        ProfitDtos.SnapshotVO vo = service.compute(9505L);

        assertThat(vo.getStatus()).isEqualTo("FAILED");
        assertThat(vo.getFailReason()).hasSize(255);
        verify(eventBus).publish(any(ProfitEvent.Failed.class));
    }

    @Test
    @DisplayName("状态非法/不存在：非 PENDING 核算 → SNAPSHOT_STATE_INVALID；不存在 → SNAPSHOT_NOT_FOUND")
    void computeRejectsInvalidStateAndMissing() {
        ProfitSnapshot done = snapshot(9506L, "COMPLETED", "EQUAL", null);
        when(snapshotMapper.selectById(9506L)).thenReturn(done);
        assertProfitError(() -> service.compute(9506L), ProfitErrorCode.SNAPSHOT_STATE_INVALID);
        verify(snapshotMapper, never()).updateById(any(ProfitSnapshot.class));

        when(snapshotMapper.selectById(9999L)).thenReturn(null);
        assertProfitError(() -> service.compute(9999L), ProfitErrorCode.SNAPSHOT_NOT_FOUND);
        assertProfitError(() -> service.getDetail(9999L), ProfitErrorCode.SNAPSHOT_NOT_FOUND);
        assertProfitError(() -> service.getDetail(null), ProfitErrorCode.SNAPSHOT_NOT_FOUND);
    }

    // ------------------------------------------------------------------ read

    @Test
    @DisplayName("详情：返回段分摊与分润明细并计算留存利润")
    void getDetailReturnsItems() {
        ProfitSnapshot snap = snapshot(9501L, "COMPLETED", "EQUAL", null);
        snap.setRevenueAmount(new BigDecimal("1000.0000"));
        snap.setCostAmount(new BigDecimal("400.0000"));
        snap.setGrossProfit(new BigDecimal("600.0000"));
        snap.setGrossMarginPct(new BigDecimal("60.0000"));
        snap.setShareTotal(new BigDecimal("180.0000"));
        when(snapshotMapper.selectById(9501L)).thenReturn(snap);

        ProfitAllocationItem a1 = new ProfitAllocationItem();
        a1.setId(1L);
        a1.setSnapshotId(9501L);
        a1.setSegmentId(9001L);
        a1.setSegmentNoLabel("SEG-A");
        a1.setSegmentMode("SEA");
        a1.setBasisValue(new BigDecimal("1.0000"));
        a1.setRatio(new BigDecimal("0.500000"));
        a1.setRevenueAllocated(new BigDecimal("500.0000"));
        a1.setDirectCost(new BigDecimal("100.0000"));
        a1.setSharedCost(new BigDecimal("150.0000"));
        a1.setCostAllocated(new BigDecimal("250.0000"));
        a1.setGrossProfit(new BigDecimal("250.0000"));
        ProfitAllocationItem a2 = new ProfitAllocationItem();
        a2.setId(2L);
        a2.setSnapshotId(9501L);
        a2.setSegmentId(9002L);
        ProfitShareItem s1 = new ProfitShareItem();
        s1.setId(11L);
        s1.setSnapshotId(9501L);
        s1.setRuleId(71L);
        s1.setPartnerType("SALES");
        s1.setPartnerId(77L);
        s1.setShareBase(new BigDecimal("600.0000"));
        s1.setShareRate(new BigDecimal("0.100000"));
        s1.setShareAmount(new BigDecimal("60.0000"));
        ProfitShareItem s2 = new ProfitShareItem();
        s2.setId(12L);
        s2.setSnapshotId(9501L);
        s2.setRuleId(72L);
        when(allocMapper.selectList(any())).thenReturn(List.of(a1, a2));
        when(shareItemMapper.selectList(any())).thenReturn(List.of(s1, s2));

        ProfitDtos.SnapshotVO vo = service.getDetail(9501L);

        assertThat(vo.getAllocationItems()).hasSize(2);
        assertThat(vo.getAllocationItems().get(0).getSegmentId()).isEqualTo(9001L);
        assertThat(vo.getAllocationItems().get(0).getCostAllocated()).isEqualByComparingTo("250.0000");
        assertThat(vo.getShareItems()).hasSize(2);
        assertThat(vo.getShareItems().get(0).getShareAmount()).isEqualByComparingTo("60.0000");
        assertThat(vo.getShareItems().get(1).getRuleId()).isEqualTo(72L);
        assertThat(vo.getRetainedProfit()).isEqualByComparingTo("420.0000");
    }

    @Test
    @DisplayName("分页：列表返回快照头（不带明细）")
    void pageReturnsHeadersOnly() {
        ProfitSnapshot snap = snapshot(9501L, "COMPLETED", "EQUAL", null);
        snap.setRevenueAmount(new BigDecimal("1000.0000"));
        snap.setCostAmount(new BigDecimal("400.0000"));
        snap.setGrossProfit(new BigDecimal("600.0000"));
        snap.setShareTotal(new BigDecimal("180.0000"));
        Page<ProfitSnapshot> page = new Page<>(1, 20);
        page.setRecords(new ArrayList<>(List.of(snap)));
        page.setTotal(1);
        when(snapshotMapper.selectPage(any(Page.class), any())).thenReturn(page);

        PageResult<ProfitDtos.SnapshotVO> res = service.page(1, 20, "COMPLETED", 8001L, "PFT");

        assertThat(res.getTotal()).isEqualTo(1);
        assertThat(res.getRecords()).hasSize(1);
        ProfitDtos.SnapshotVO vo = res.getRecords().get(0);
        assertThat(vo.getSnapshotNo()).isEqualTo("PFT20261230-0001");
        assertThat(vo.getGrossProfit()).isEqualByComparingTo("600.0000");
        assertThat(vo.getRetainedProfit()).isEqualByComparingTo("420.0000");
        assertThat(vo.getAllocationItems()).isNull();
        assertThat(vo.getShareItems()).isNull();
    }
}
