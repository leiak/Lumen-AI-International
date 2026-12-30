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
import com.lumen.profit.entity.ProfitOrderRow;
import com.lumen.profit.entity.ProfitSegmentRow;
import com.lumen.profit.event.ProfitEvent;
import com.lumen.profit.mapper.OrderCostItemMapper;
import com.lumen.profit.mapper.ProfitViewMapper;
import com.lumen.profit.service.impl.ProfitCostItemServiceImpl;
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
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 4.56 成本归集服务单测（Mockito）：默认币种/汇率、异币种换算、校验、事件、分页. */
@ExtendWith(MockitoExtension.class)
@DisplayName("ProfitCostItemService 成本归集单测")
class ProfitCostItemServiceTest {

    @Mock private OrderCostItemMapper costMapper;
    @Mock private ProfitViewMapper viewMapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private EventBus eventBus;

    @InjectMocks private ProfitCostItemServiceImpl service;

    @BeforeEach
    void setUp() {
        TenantContext.set(1L);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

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
        s.setSegmentNoLabel(label);
        s.setSegmentMode(mode);
        s.setCarrierId(carrierId);
        s.setSegmentStatus("PENDING");
        return s;
    }

    private static ProfitDtos.CreateCostItemRequest req() {
        ProfitDtos.CreateCostItemRequest r = new ProfitDtos.CreateCostItemRequest();
        r.setOrderId(8001L);
        r.setCostType("FREIGHT");
        r.setAmount(new BigDecimal("1000"));
        return r;
    }

    private static void assertProfitError(Runnable action, ProfitErrorCode expected) {
        assertThatThrownBy(action::run)
                .isInstanceOf(ProfitException.class)
                .satisfies(e -> assertThat(((ProfitException) e).getErrorCode()).isEqualTo(expected));
    }

    @Test
    @DisplayName("创建：缺省币种/汇率 → 取委托单结算币种、汇率 1、本币=原币；生成 CST 单号并发 profit.cost.recorded")
    void createDefaultsAndPublishesEvent() {
        when(viewMapper.selectOrder(1L, 8001L)).thenReturn(order());
        when(numberGenerator.generate("COST_ITEM")).thenReturn("CST20261230-0001");
        when(costMapper.insert(any(OrderCostItem.class))).thenAnswer(inv -> {
            OrderCostItem it = inv.getArgument(0);
            it.setId(6001L);
            return 1;
        });

        ProfitDtos.CostItemVO vo = service.create(req());

        assertThat(vo.getId()).isEqualTo(6001L);
        assertThat(vo.getCostNo()).isEqualTo("CST20261230-0001");
        assertThat(vo.getCurrencyCode()).isEqualTo("CNY");
        assertThat(vo.getExchangeRate()).isEqualByComparingTo("1");
        assertThat(vo.getBaseAmount()).isEqualByComparingTo("1000.0000");
        assertThat(vo.getAmount()).isEqualByComparingTo("1000.0000");
        assertThat(vo.getSegmentId()).isNull();

        ArgumentCaptor<OrderCostItem> saved = ArgumentCaptor.forClass(OrderCostItem.class);
        verify(costMapper).insert(saved.capture());
        assertThat(saved.getValue().getTenantId()).isEqualTo(1L);
        assertThat(saved.getValue().getOrderId()).isEqualTo(8001L);
        assertThat(saved.getValue().getCostType()).isEqualTo("FREIGHT");

        ArgumentCaptor<DomainEvent> ev = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus).publish(ev.capture());
        assertThat(ev.getValue()).isInstanceOf(ProfitEvent.CostRecorded.class);
        ProfitEvent.CostRecorded cost = (ProfitEvent.CostRecorded) ev.getValue();
        assertThat(cost.eventType()).isEqualTo("profit.cost.recorded");
        assertThat(cost.aggregateId()).isEqualTo("6001");
        assertThat(cost.getCostItemId()).isEqualTo(6001L);
        assertThat(cost.getOrderId()).isEqualTo(8001L);
        assertThat(cost.getSegmentId()).isNull();
        assertThat(cost.getCostType()).isEqualTo("FREIGHT");
        assertThat(cost.getBaseAmount()).isEqualByComparingTo("1000.0000");
    }

    @Test
    @DisplayName("创建：异币种按汇率折算本币（USD 100.50 × 7.2 = 723.6000），段归属校验通过")
    void createForeignCurrencyAndSegment() {
        when(viewMapper.selectOrder(1L, 8001L)).thenReturn(order());
        when(viewMapper.selectSegments(1L, 8001L)).thenReturn(List.of(seg(9001L, "SEG-A", "SEA", 501L)));
        when(numberGenerator.generate("COST_ITEM")).thenReturn("CST20261230-0002");
        when(costMapper.insert(any(OrderCostItem.class))).thenAnswer(inv -> 1);

        ProfitDtos.CreateCostItemRequest q = req();
        q.setSegmentId(9001L);
        q.setCurrencyCode("usd");
        q.setExchangeRate(new BigDecimal("7.2"));
        q.setAmount(new BigDecimal("100.50"));

        ProfitDtos.CostItemVO vo = service.create(q);

        assertThat(vo.getCurrencyCode()).isEqualTo("USD");
        assertThat(vo.getExchangeRate()).isEqualByComparingTo("7.2");
        assertThat(vo.getBaseAmount()).isEqualByComparingTo("723.6000");
        assertThat(vo.getSegmentId()).isEqualTo(9001L);

        ArgumentCaptor<DomainEvent> ev = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus).publish(ev.capture());
        assertThat(((ProfitEvent.CostRecorded) ev.getValue()).getSegmentId()).isEqualTo(9001L);
        assertThat(((ProfitEvent.CostRecorded) ev.getValue()).getBaseAmount()).isEqualByComparingTo("723.6000");
    }

    @Test
    @DisplayName("委托单不存在 → ORDER_NOT_FOUND，无副作用")
    void createUnknownOrder() {
        when(viewMapper.selectOrder(1L, 8001L)).thenReturn(null);
        assertProfitError(() -> service.create(req()), ProfitErrorCode.ORDER_NOT_FOUND);
        verifyNoInteractions(costMapper, eventBus);
    }

    @Test
    @DisplayName("段不属于该单可分摊段 → SEGMENT_NOT_FOUND，无副作用")
    void createSegmentNotInOrder() {
        when(viewMapper.selectOrder(1L, 8001L)).thenReturn(order());
        when(viewMapper.selectSegments(1L, 8001L)).thenReturn(List.of(seg(9001L, "SEG-A", "SEA", 501L)));
        ProfitDtos.CreateCostItemRequest q = req();
        q.setSegmentId(9002L);
        assertProfitError(() -> service.create(q), ProfitErrorCode.SEGMENT_NOT_FOUND);
        verify(costMapper, never()).insert(any(OrderCostItem.class));
        verifyNoInteractions(eventBus);
    }

    @Test
    @DisplayName("参数非法（成本类型/金额/币种/汇率/同币种汇率≠1）→ PARAM_INVALID，无副作用")
    void createRejectsInvalidParams() {
        lenient().when(viewMapper.selectOrder(1L, 8001L)).thenReturn(order());

        ProfitDtos.CreateCostItemRequest badType = req();
        badType.setCostType("BOGUS");
        assertProfitError(() -> service.create(badType), ProfitErrorCode.PARAM_INVALID);

        ProfitDtos.CreateCostItemRequest zero = req();
        zero.setAmount(BigDecimal.ZERO);
        assertProfitError(() -> service.create(zero), ProfitErrorCode.PARAM_INVALID);

        ProfitDtos.CreateCostItemRequest nullAmount = req();
        nullAmount.setAmount(null);
        assertProfitError(() -> service.create(nullAmount), ProfitErrorCode.PARAM_INVALID);

        ProfitDtos.CreateCostItemRequest badCurrency = req();
        badCurrency.setCurrencyCode("US");
        assertProfitError(() -> service.create(badCurrency), ProfitErrorCode.PARAM_INVALID);

        ProfitDtos.CreateCostItemRequest zeroRate = req();
        zeroRate.setCurrencyCode("USD");
        zeroRate.setExchangeRate(BigDecimal.ZERO);
        assertProfitError(() -> service.create(zeroRate), ProfitErrorCode.PARAM_INVALID);

        ProfitDtos.CreateCostItemRequest sameCurrencyRate = req();
        sameCurrencyRate.setCurrencyCode("CNY");
        sameCurrencyRate.setExchangeRate(new BigDecimal("2"));
        assertProfitError(() -> service.create(sameCurrencyRate), ProfitErrorCode.PARAM_INVALID);

        assertProfitError(() -> service.create(null), ProfitErrorCode.PARAM_INVALID);

        verify(costMapper, never()).insert(any(OrderCostItem.class));
        verifyNoInteractions(eventBus);
    }

    @Test
    @DisplayName("分页：透传 orderId/costType 过滤并映射 VO")
    void pageMapsRecords() {
        OrderCostItem item = new OrderCostItem();
        item.setId(6001L);
        item.setTenantId(1L);
        item.setCostNo("CST20261230-0001");
        item.setOrderId(8001L);
        item.setSegmentId(9001L);
        item.setCostType("FREIGHT");
        item.setAmount(new BigDecimal("1000.0000"));
        item.setCurrencyCode("CNY");
        item.setExchangeRate(new BigDecimal("1.000000"));
        item.setBaseAmount(new BigDecimal("1000.0000"));
        Page<OrderCostItem> page = new Page<>(2, 5);
        page.setRecords(List.of(item));
        page.setTotal(6);
        when(costMapper.selectPage(any(Page.class), any())).thenReturn(page);

        PageResult<ProfitDtos.CostItemVO> res = service.page(2, 5, 8001L, "FREIGHT");

        assertThat(res.getTotal()).isEqualTo(6);
        assertThat(res.getPageNum()).isEqualTo(2);
        assertThat(res.getRecords()).hasSize(1);
        assertThat(res.getRecords().get(0).getCostNo()).isEqualTo("CST20261230-0001");
        assertThat(res.getRecords().get(0).getSegmentId()).isEqualTo(9001L);
        assertThat(res.getRecords().get(0).getBaseAmount()).isEqualByComparingTo("1000.0000");
    }
}
