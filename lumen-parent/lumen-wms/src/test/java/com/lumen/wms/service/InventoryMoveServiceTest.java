package com.lumen.wms.service;

import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.EventBus;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.wms.WmsConstants;
import com.lumen.wms.dto.MoveDtos;
import com.lumen.wms.entity.WmsItem;
import com.lumen.wms.entity.WmsLocation;
import com.lumen.wms.entity.WmsMoveLine;
import com.lumen.wms.entity.WmsMoveOrder;
import com.lumen.wms.entity.WmsWarehouse;
import com.lumen.wms.error.WmsErrorCode;
import com.lumen.wms.event.WmsOperationEvent;
import com.lumen.wms.exception.IllegalNoteStateException;
import com.lumen.wms.exception.InsufficientInventoryException;
import com.lumen.wms.exception.ItemNotFoundException;
import com.lumen.wms.exception.WarehouseNotFoundException;
import com.lumen.wms.exception.WmsException;
import com.lumen.wms.mapper.WmsItemMapper;
import com.lumen.wms.mapper.WmsLocationMapper;
import com.lumen.wms.mapper.WmsMoveOrderMapper;
import com.lumen.wms.mapper.WmsWarehouseMapper;
import com.lumen.wms.service.impl.InventoryMoveServiceImpl;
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
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 4.54 移库服务单测（纯 Mockito）. */
@ExtendWith(MockitoExtension.class)
@DisplayName("InventoryMoveService 移库单测")
class InventoryMoveServiceTest {

    @Mock private WmsMoveOrderMapper mapper;
    @Mock private WmsWarehouseMapper warehouseMapper;
    @Mock private WmsLocationMapper locationMapper;
    @Mock private WmsItemMapper itemMapper;
    @Mock private WmsInventoryService inventoryService;
    @Mock private NumberGenerator numberGenerator;
    @Mock private EventBus eventBus;

    @InjectMocks private InventoryMoveServiceImpl service;

    private WmsWarehouse warehouse;
    private WmsLocation locFrom;
    private WmsLocation locTo;
    private WmsItem item;

    @BeforeEach
    void setUp() {
        TenantContext.set(1L);
        warehouse = new WmsWarehouse();
        warehouse.setId(10L);
        warehouse.setTenantId(1L);
        warehouse.setStatus(WmsConstants.LOC_ACTIVE);

        locFrom = location(101L, 10L, WmsConstants.LOC_ACTIVE);
        locTo = location(102L, 10L, WmsConstants.LOC_ACTIVE);

        item = new WmsItem();
        item.setId(501L);
        item.setTenantId(1L);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private static WmsLocation location(Long id, Long warehouseId, String status) {
        WmsLocation l = new WmsLocation();
        l.setId(id);
        l.setWarehouseId(warehouseId);
        l.setStatus(status);
        return l;
    }

    private static MoveDtos.MoveLineInput input(Long itemId, Long from, Long to, String qty) {
        MoveDtos.MoveLineInput in = new MoveDtos.MoveLineInput();
        in.setItemId(itemId);
        in.setFromLocationId(from);
        in.setToLocationId(to);
        in.setQty(new BigDecimal(qty));
        return in;
    }

    private static MoveDtos.CreateMoveRequest createReq(List<MoveDtos.MoveLineInput> lines) {
        MoveDtos.CreateMoveRequest req = new MoveDtos.CreateMoveRequest();
        req.setWarehouseId(10L);
        req.setReason("库位整理");
        req.setRemark("r1");
        req.setLines(lines);
        return req;
    }

    private WmsMoveOrder draftOrder(String status) {
        WmsMoveOrder order = new WmsMoveOrder();
        order.setId(900L);
        order.setTenantId(1L);
        order.setMoveNo("MV20261229-0001");
        order.setWarehouseId(10L);
        order.setStatus(status);
        return order;
    }

    private void stubMasterData() {
        lenient().when(warehouseMapper.selectById(10L)).thenReturn(warehouse);
        lenient().when(locationMapper.selectById(101L)).thenReturn(locFrom);
        lenient().when(locationMapper.selectById(102L)).thenReturn(locTo);
        lenient().when(itemMapper.selectById(501L)).thenReturn(item);
        lenient().when(itemMapper.selectById(502L)).thenReturn(item);
    }

    private void stubCreateInsert() {
        doAnswer(inv -> {
            WmsMoveOrder o = inv.getArgument(0);
            o.setId(900L);
            return 1;
        }).when(mapper).insert(any(WmsMoveOrder.class));
        when(numberGenerator.generate(WmsConstants.NO_MOVE)).thenReturn("MV20261229-0001");
    }

    // ---------------------------------------------------------------- create

    @Test
    @DisplayName("创建：生成 MV 单号、状态 DRAFT、行落库（lineNo 递增）")
    void createGeneratesNoAndPersistsDraftWithLines() {
        stubMasterData();
        stubCreateInsert();

        MoveDtos.MoveOrderVO vo = service.create(createReq(List.of(
                input(501L, 101L, 102L, "30"),
                input(502L, 101L, 102L, "5"))));

        assertThat(vo.getMoveNo()).isEqualTo("MV20261229-0001");
        assertThat(vo.getStatus()).isEqualTo(WmsConstants.MOVE_DRAFT);
        assertThat(vo.getId()).isEqualTo(900L);
        assertThat(vo.getWarehouseId()).isEqualTo(10L);
        assertThat(vo.getLines()).hasSize(2);
        assertThat(vo.getLines().get(0).getLineNo()).isEqualTo(1);
        assertThat(vo.getLines().get(0).getMoveId()).isEqualTo(900L);
        assertThat(vo.getLines().get(1).getLineNo()).isEqualTo(2);

        ArgumentCaptor<WmsMoveOrder> orderCap = ArgumentCaptor.forClass(WmsMoveOrder.class);
        verify(mapper).insert(orderCap.capture());
        assertThat(orderCap.getValue().getStatus()).isEqualTo(WmsConstants.MOVE_DRAFT);
        assertThat(orderCap.getValue().getTenantId()).isEqualTo(1L);
        assertThat(orderCap.getValue().getMoveNo()).isEqualTo("MV20261229-0001");

        ArgumentCaptor<WmsMoveLine> lineCap = ArgumentCaptor.forClass(WmsMoveLine.class);
        verify(mapper, times(2)).insertLine(lineCap.capture());
        assertThat(lineCap.getAllValues()).extracting(WmsMoveLine::getLineNo).containsExactly(1, 2);
        assertThat(lineCap.getAllValues()).extracting(WmsMoveLine::getItemId).containsExactly(501L, 502L);
        assertThat(lineCap.getAllValues()).allMatch(l -> l.getTenantId().equals(1L) && l.getMoveId().equals(900L));
    }

    @Test
    @DisplayName("创建：仓库不存在抛 50001")
    void createRejectsMissingWarehouse() {
        when(warehouseMapper.selectById(10L)).thenReturn(null);
        assertThatThrownBy(() -> service.create(createReq(List.of(input(501L, 101L, 102L, "1")))))
                .isInstanceOf(WarehouseNotFoundException.class);
        verify(mapper, never()).insert(any(WmsMoveOrder.class));
    }

    @Test
    @DisplayName("创建：库位不存在/非 ACTIVE/跨仓/同库位 → MOVE_LOCATION_INVALID")
    void createRejectsInvalidLocations() {
        lenient().when(warehouseMapper.selectById(10L)).thenReturn(warehouse);

        // a) 源库位不存在
        lenient().when(locationMapper.selectById(101L)).thenReturn(null);
        assertMoveLocInvalid(input(501L, 101L, 102L, "1"));

        // b) 非 ACTIVE
        lenient().when(locationMapper.selectById(101L)).thenReturn(location(101L, 10L, WmsConstants.LOC_FROZEN));
        assertMoveLocInvalid(input(501L, 101L, 102L, "1"));

        // c) 跨仓（目标库位属别的仓）
        lenient().when(locationMapper.selectById(101L)).thenReturn(locFrom);
        lenient().when(locationMapper.selectById(102L)).thenReturn(location(102L, 99L, WmsConstants.LOC_ACTIVE));
        assertMoveLocInvalid(input(501L, 101L, 102L, "1"));

        // d) 源=目标
        lenient().when(locationMapper.selectById(102L)).thenReturn(locTo);
        assertMoveLocInvalid(input(501L, 101L, 101L, "1"));
    }

    private void assertMoveLocInvalid(MoveDtos.MoveLineInput line) {
        assertThatThrownBy(() -> service.create(createReq(List.of(line))))
                .isInstanceOfSatisfying(WmsException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(WmsErrorCode.MOVE_LOCATION_INVALID));
    }

    @Test
    @DisplayName("创建：货品不存在抛 50003")
    void createRejectsMissingItem() {
        when(warehouseMapper.selectById(10L)).thenReturn(warehouse);
        when(locationMapper.selectById(101L)).thenReturn(locFrom);
        when(locationMapper.selectById(102L)).thenReturn(locTo);
        when(itemMapper.selectById(501L)).thenReturn(null);
        assertThatThrownBy(() -> service.create(createReq(List.of(input(501L, 101L, 102L, "1")))))
                .isInstanceOf(ItemNotFoundException.class);
        verify(mapper, never()).insert(any(WmsMoveOrder.class));
    }

    @Test
    @DisplayName("创建：空行抛 50015")
    void createRejectsEmptyLines() {
        assertThatThrownBy(() -> service.create(createReq(List.of())))
                .isInstanceOf(IllegalNoteStateException.class);
        verifyNoInteractions(warehouseMapper, mapper);
    }

    // ---------------------------------------------------- update/delete/cancel

    @Test
    @DisplayName("更新/删除/取消仅 DRAFT；DONE 拒绝 50015")
    void nonDraftRejectedForMutation() {
        WmsMoveOrder done = draftOrder(WmsConstants.MOVE_DONE);
        when(mapper.selectById(900L)).thenReturn(done);

        MoveDtos.UpdateMoveRequest upd = new MoveDtos.UpdateMoveRequest();
        upd.setReason("x");
        assertThatThrownBy(() -> service.update(900L, upd)).isInstanceOf(IllegalNoteStateException.class);
        assertThatThrownBy(() -> service.delete(900L)).isInstanceOf(IllegalNoteStateException.class);
        assertThatThrownBy(() -> service.cancel(900L)).isInstanceOf(IllegalNoteStateException.class);
        assertThatThrownBy(() -> service.execute(900L)).isInstanceOf(IllegalNoteStateException.class);
        verify(mapper, never()).updateById(any(WmsMoveOrder.class));
        verify(mapper, never()).deleteById(any(Long.class));
    }

    @Test
    @DisplayName("更新 DRAFT：改 reason/remark，lines 非空整量替换（物理删旧 + 插新）")
    void updateDraftReplacesLines() {
        WmsMoveOrder draft = draftOrder(WmsConstants.MOVE_DRAFT);
        when(mapper.selectById(900L)).thenReturn(draft);
        stubMasterData();

        MoveDtos.UpdateMoveRequest upd = new MoveDtos.UpdateMoveRequest();
        upd.setReason("新原因");
        upd.setRemark("新备注");
        upd.setLines(List.of(input(501L, 101L, 102L, "8")));

        MoveDtos.MoveOrderVO vo = service.update(900L, upd);

        assertThat(vo.getReason()).isEqualTo("新原因");
        assertThat(vo.getRemark()).isEqualTo("新备注");
        assertThat(vo.getLines()).hasSize(1);
        assertThat(vo.getLines().get(0).getQty()).isEqualByComparingTo("8");
        verify(mapper).deleteLinesByMoveId(900L);
        verify(mapper).insertLine(any(WmsMoveLine.class));
        verify(mapper).updateById(draft);
    }

    @Test
    @DisplayName("删除 DRAFT：逻辑删主单 + 物理删行")
    void deleteDraft() {
        WmsMoveOrder draft = draftOrder(WmsConstants.MOVE_DRAFT);
        when(mapper.selectById(900L)).thenReturn(draft);

        service.delete(900L);

        verify(mapper).deleteById(900L);
        verify(mapper).deleteLinesByMoveId(900L);
        verifyNoInteractions(inventoryService, eventBus);
    }

    // ---------------------------------------------------------------- execute

    @Test
    @DisplayName("执行：逐行 adjustDelta(-qty) 再 addQty(+qty)，置 DONE、executedAt 非空并发布 wms.move.completed")
    void executeMovesInventoryAndPublishesEvent() {
        WmsMoveOrder draft = draftOrder(WmsConstants.MOVE_DRAFT);
        WmsMoveLine l1 = line(1L, 900L, 1, 501L, 101L, 102L, "30");
        WmsMoveLine l2 = line(2L, 900L, 2, 502L, 101L, 102L, "5");
        when(mapper.selectById(900L)).thenReturn(draft);
        when(mapper.selectLinesByMoveId(900L)).thenReturn(List.of(l1, l2));
        stubMasterData();

        MoveDtos.MoveOrderVO vo = service.execute(900L);

        var order = inOrder(inventoryService);
        order.verify(inventoryService).adjustDelta(10L, 101L, 501L, new BigDecimal("-30"));
        order.verify(inventoryService).addQty(10L, 102L, 501L, new BigDecimal("30"));
        order.verify(inventoryService).adjustDelta(10L, 101L, 502L, new BigDecimal("-5"));
        order.verify(inventoryService).addQty(10L, 102L, 502L, new BigDecimal("5"));

        assertThat(draft.getStatus()).isEqualTo(WmsConstants.MOVE_DONE);
        assertThat(draft.getExecutedAt()).isNotNull();
        assertThat(vo.getStatus()).isEqualTo(WmsConstants.MOVE_DONE);
        verify(mapper).updateById(draft);

        ArgumentCaptor<DomainEvent> evtCap = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus).publish(evtCap.capture());
        assertThat(evtCap.getValue()).isInstanceOf(WmsOperationEvent.MoveCompleted.class);
        WmsOperationEvent.MoveCompleted evt = (WmsOperationEvent.MoveCompleted) evtCap.getValue();
        assertThat(evt.eventType()).isEqualTo(WmsOperationEvent.MOVE_COMPLETED);
        assertThat(evt.tenantId()).isEqualTo(1L);
        assertThat(evt.aggregateId()).isEqualTo("900");
        assertThat(evt.getWarehouseId()).isEqualTo(10L);
        assertThat(evt.getLineCount()).isEqualTo(2);
        assertThat(evt.getTotalQty()).isEqualByComparingTo("35");
    }

    @Test
    @DisplayName("执行失败：adjustDelta 抛 InsufficientInventoryException 透传、不调用 addQty、不改状态不发事件")
    void executeFailurePropagatesAndSkipsAddQty() {
        WmsMoveOrder draft = draftOrder(WmsConstants.MOVE_DRAFT);
        WmsMoveLine l1 = line(1L, 900L, 1, 501L, 101L, 102L, "30");
        when(mapper.selectById(900L)).thenReturn(draft);
        when(mapper.selectLinesByMoveId(900L)).thenReturn(List.of(l1));
        stubMasterData();
        when(inventoryService.adjustDelta(10L, 101L, 501L, new BigDecimal("-30")))
                .thenThrow(new InsufficientInventoryException(10L, 101L, 501L));

        assertThatThrownBy(() -> service.execute(900L))
                .isInstanceOf(InsufficientInventoryException.class);

        verify(inventoryService, never()).addQty(any(), any(), any(), any());
        verify(mapper, never()).updateById(any(WmsMoveOrder.class));
        verifyNoInteractions(eventBus);
        assertThat(draft.getStatus()).isEqualTo(WmsConstants.MOVE_DRAFT);
    }

    @Test
    @DisplayName("执行：空行拒绝 50015")
    void executeRejectsEmptyLines() {
        WmsMoveOrder draft = draftOrder(WmsConstants.MOVE_DRAFT);
        when(mapper.selectById(900L)).thenReturn(draft);
        when(mapper.selectLinesByMoveId(900L)).thenReturn(List.of());
        assertThatThrownBy(() -> service.execute(900L)).isInstanceOf(IllegalNoteStateException.class);
        verifyNoInteractions(inventoryService, eventBus);
    }

    // ---------------------------------------------------------------- cancel

    @Test
    @DisplayName("取消 DRAFT：置 CANCELLED、写 cancelledAt、不调库存、不发事件")
    void cancelDraft() {
        WmsMoveOrder draft = draftOrder(WmsConstants.MOVE_DRAFT);
        when(mapper.selectById(900L)).thenReturn(draft);
        when(mapper.selectLinesByMoveId(900L)).thenReturn(List.of());

        MoveDtos.MoveOrderVO vo = service.cancel(900L);

        assertThat(draft.getStatus()).isEqualTo(WmsConstants.MOVE_CANCELLED);
        assertThat(draft.getCancelledAt()).isNotNull();
        assertThat(vo.getStatus()).isEqualTo(WmsConstants.MOVE_CANCELLED);
        verify(mapper).updateById(draft);
        verifyNoInteractions(inventoryService, eventBus);
    }

    private static WmsMoveLine line(Long id, Long moveId, int lineNo, Long itemId,
                                    Long from, Long to, String qty) {
        WmsMoveLine l = new WmsMoveLine();
        l.setId(id);
        l.setTenantId(1L);
        l.setMoveId(moveId);
        l.setLineNo(lineNo);
        l.setItemId(itemId);
        l.setFromLocationId(from);
        l.setToLocationId(to);
        l.setQty(new BigDecimal(qty));
        return l;
    }
}
