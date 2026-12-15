package com.lumen.reverse.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.reverse.ReverseErrorCode;
import com.lumen.reverse.ReverseException;
import com.lumen.reverse.dto.ReverseDtos;
import com.lumen.reverse.entity.ReturnInspection;
import com.lumen.reverse.entity.ReturnOrder;
import com.lumen.reverse.entity.ReturnOrderItem;
import com.lumen.reverse.entity.ReturnRequest;
import com.lumen.reverse.event.ReverseEvent;
import com.lumen.reverse.mapper.ReturnInspectionMapper;
import com.lumen.reverse.mapper.ReturnOrderItemMapper;
import com.lumen.reverse.mapper.ReturnOrderMapper;
import com.lumen.reverse.mapper.ReturnRequestMapper;
import com.lumen.reverse.service.impl.ReturnOrderServiceImpl;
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
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 逆向单、收货与质检处置单测. */
@ExtendWith(MockitoExtension.class)
class ReturnOrderServiceTest {
    @Mock private ReturnOrderMapper mapper;
    @Mock private ReturnOrderItemMapper itemMapper;
    @Mock private ReturnInspectionMapper inspectionMapper;
    @Mock private ReturnRequestMapper requestMapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private StateMachineEngine stateMachineEngine;
    @Mock private EventBus eventBus;
    @Mock private InventoryPort inventoryPort;

    private ReturnOrderService service;

    @BeforeEach
    void setUp() {
        org.apache.ibatis.builder.MapperBuilderAssistant assistant =
                new org.apache.ibatis.builder.MapperBuilderAssistant(
                        new com.baomidou.mybatisplus.core.MybatisConfiguration(), "");
        assistant.setCurrentNamespace(ReturnOrder.class.getName());
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, ReturnOrder.class);
        service = new ReturnOrderServiceImpl(mapper, itemMapper, inspectionMapper, requestMapper,
                numberGenerator, stateMachineEngine, eventBus, inventoryPort);
    }

    @Test
    @DisplayName("生成逆向单：RTN 编号 + 回填 request + 不重复发 executing")
    void generate() {
        when(mapper.selectOne(any())).thenReturn(null);
        when(requestMapper.selectOne(any())).thenReturn(request());
        when(numberGenerator.generate("RTN")).thenReturn("RTN-ORD-001");
        when(mapper.insert(any(ReturnOrder.class))).thenReturn(1);

        ReverseDtos.OrderView view = service.generate(1L, 5L);

        assertThat(view.returnOrderNo()).isEqualTo("RTN-ORD-001");
        assertThat(view.returnOrderStatus()).isEqualTo("PENDING_RECEIVE");
        verify(requestMapper, times(1)).updateById(any(ReturnRequest.class));
        verify(eventBus, times(0)).publish(any());
    }

    @Test
    @DisplayName("生成幂等：命中既有逆向单直接返回")
    void generateIdempotent() {
        when(mapper.selectOne(any())).thenReturn(order("PENDING_RECEIVE"));
        service.generate(1L, 5L);
        verify(mapper, times(0)).insert(any(ReturnOrder.class));
    }

    @Test
    @DisplayName("收货：落明细 + rv.received")
    void receive() {
        when(mapper.selectOne(any())).thenReturn(order("PENDING_RECEIVE"));
        when(itemMapper.insert(any(ReturnOrderItem.class))).thenReturn(1);
        when(mapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(itemMapper.selectList(any())).thenReturn(List.of());

        ReverseDtos.OrderView view = service.receive(1L, 7L,
                new ReverseDtos.ReceiveRequest(List.of(
                        new ReverseDtos.ReceiveItem("SKU-1", BigDecimal.ONE, "B1"))));

        assertThat(view.returnOrderStatus()).isEqualTo("RECEIVED");
        verify(itemMapper, times(1)).insert(any(ReturnOrderItem.class));
        verify(eventBus, times(1)).publish(any());
    }

    @Test
    @DisplayName("收货明细负数数量被拒")
    void receiveNegativeQtyRejected() {
        when(mapper.selectOne(any())).thenReturn(order("PENDING_RECEIVE"));
        assertThatThrownBy(() -> service.receive(1L, 7L,
                new ReverseDtos.ReceiveRequest(List.of(
                        new ReverseDtos.ReceiveItem("SKU-1", BigDecimal.valueOf(-1), "B1")))))
                .isInstanceOf(ReverseException.class)
                .extracting(e -> ((ReverseException) e).getErrorCode().getCode())
                .isEqualTo(ReverseErrorCode.ITEM_QTY_INVALID.getCode());
    }

    @Test
    @DisplayName("处置 SELLABLE→RESTOCKED + 库存端口 + rv.restock")
    void disposeRestock() {
        when(mapper.selectOne(any())).thenReturn(order("INSPECTING"));
        when(inspectionMapper.insert(any(ReturnInspection.class))).thenReturn(1);
        when(mapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(itemMapper.selectList(any())).thenReturn(List.of());

        ReverseDtos.OrderView view = service.dispose(1L, 7L,
                new ReverseDtos.DisposeRequest(88L, "SELLABLE", null, "ok", null));

        assertThat(view.returnOrderStatus()).isEqualTo("RESTOCKED");
        verify(inventoryPort, times(1)).applyDisposition(1L, 7L, "RESTOCK");
        ArgumentCaptor<com.lumen.extension.outbox.DomainEvent> captor =
                ArgumentCaptor.forClass(com.lumen.extension.outbox.DomainEvent.class);
        verify(eventBus, times(1)).publish(captor.capture());
        assertThat(captor.getValue().eventType()).isEqualTo(ReverseEvent.RV_RESTOCK);
    }

    @Test
    @DisplayName("处置 SCRAP→SCRAPPED")
    void disposeScrap() {
        when(mapper.selectOne(any())).thenReturn(order("INSPECTING"));
        when(inspectionMapper.insert(any(ReturnInspection.class))).thenReturn(1);
        when(mapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(itemMapper.selectList(any())).thenReturn(List.of());

        ReverseDtos.OrderView view = service.dispose(1L, 7L,
                new ReverseDtos.DisposeRequest(88L, "SCRAP", "破损报废", "x", null));

        assertThat(view.returnOrderStatus()).isEqualTo("SCRAPPED");
        verify(inventoryPort, times(1)).applyDisposition(1L, 7L, "SCRAP");
    }

    @Test
    @DisplayName("质检记录查询：按租户+逆向单返回处置视图")
    void inspections() {
        ReturnInspection inspection = new ReturnInspection();
        inspection.setId(9L);
        inspection.setTenantId(1L);
        inspection.setReturnOrderId(7L);
        inspection.setInspectedBy(88L);
        inspection.setResult("SELLABLE");
        inspection.setDisposition("RESTOCK");
        inspection.setRemark("ok");
        when(mapper.selectOne(any())).thenReturn(order("RESTOCKED"));
        when(inspectionMapper.selectList(any())).thenReturn(List.of(inspection));

        List<ReverseDtos.InspectionView> views = service.inspections(1L, 7L);

        assertThat(views).hasSize(1);
        assertThat(views.get(0).inspectedBy()).isEqualTo(88L);
        assertThat(views.get(0).result()).isEqualTo("SELLABLE");
        assertThat(views.get(0).disposition()).isEqualTo("RESTOCK");
    }

    @Test
    @DisplayName("逆向单关单：RESTOCKED→CLOSED + rv.closed")
    void closeOrder() {
        when(mapper.selectOne(any())).thenReturn(order("RESTOCKED"));
        when(mapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(itemMapper.selectList(any())).thenReturn(List.of());

        ReverseDtos.OrderView view = service.close(1L, 7L);

        assertThat(view.returnOrderStatus()).isEqualTo("CLOSED");
        ArgumentCaptor<com.lumen.extension.outbox.DomainEvent> captor =
                ArgumentCaptor.forClass(com.lumen.extension.outbox.DomainEvent.class);
        verify(eventBus, times(1)).publish(captor.capture());
        assertThat(captor.getValue().eventType()).isEqualTo(ReverseEvent.RV_CLOSED);
    }

    @Test
    @DisplayName("非法处置结论被拒")
    void invalidResultRejected() {
        assertThatThrownBy(() -> service.dispose(1L, 7L,
                new ReverseDtos.DisposeRequest(88L, "BOGUS", null, "x", null)))
                .isInstanceOf(ReverseException.class)
                .extracting(e -> ((ReverseException) e).getErrorCode().getCode())
                .isEqualTo(ReverseErrorCode.INSPECTION_REQUIRED.getCode());
    }

    private static ReturnOrder order(String status) {
        ReturnOrder o = new ReturnOrder();
        o.setId(7L);
        o.setTenantId(1L);
        o.setReturnOrderNo("RTN-ORD-001");
        o.setRequestRef(5L);
        o.setOriginType("QUALITY");
        o.setReturnOrderStatus(status);
        return o;
    }

    private static ReturnRequest request() {
        ReturnRequest r = new ReturnRequest();
        r.setId(5L);
        r.setTenantId(1L);
        r.setOrderId(1L);
        r.setReturnType("QUALITY");
        return r;
    }

    @Test
    @DisplayName("list：按状态/退货申请过滤并按 id 倒序")
    void listFilters() {
        when(mapper.selectList(any())).thenReturn(List.of());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.lumen.reverse.entity.ReturnOrder>> cap =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        service.list(1L, "RECEIVED", 5L);
        verify(mapper).selectList(cap.capture());

        var wrapper = cap.getValue();
        String sql = wrapper.getSqlSegment();
        assertThat(wrapper.getParamNameValuePairs().values()).contains(1L, "RECEIVED", 5L);
        assertThat(sql.toUpperCase()).contains("ORDER BY", "DESC");
    }
}
