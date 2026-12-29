package com.lumen.wms.service;

import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.EventBus;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.wms.WmsConstants;
import com.lumen.wms.dto.StockCountDtos;
import com.lumen.wms.entity.WmsInventory;
import com.lumen.wms.entity.WmsItem;
import com.lumen.wms.entity.WmsLocation;
import com.lumen.wms.entity.WmsStockCount;
import com.lumen.wms.entity.WmsStockCountLine;
import com.lumen.wms.entity.WmsWarehouse;
import com.lumen.wms.error.WmsErrorCode;
import com.lumen.wms.event.WmsOperationEvent;
import com.lumen.wms.exception.IllegalNoteStateException;
import com.lumen.wms.exception.WarehouseNotFoundException;
import com.lumen.wms.exception.WmsException;
import com.lumen.wms.mapper.WmsInventoryMapper;
import com.lumen.wms.mapper.WmsItemMapper;
import com.lumen.wms.mapper.WmsLocationMapper;
import com.lumen.wms.mapper.WmsStockCountMapper;
import com.lumen.wms.mapper.WmsWarehouseMapper;
import com.lumen.wms.service.impl.StockCountServiceImpl;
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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 4.54 盘点服务单测（纯 Mockito）. */
@ExtendWith(MockitoExtension.class)
@DisplayName("StockCountService 盘点单测")
class StockCountServiceTest {

    @Mock private WmsStockCountMapper mapper;
    @Mock private WmsInventoryMapper inventoryMapper;
    @Mock private WmsLocationMapper locationMapper;
    @Mock private WmsItemMapper itemMapper;
    @Mock private WmsWarehouseMapper warehouseMapper;
    @Mock private WmsInventoryService inventoryService;
    @Mock private NumberGenerator numberGenerator;
    @Mock private EventBus eventBus;

    @InjectMocks private StockCountServiceImpl service;

    @BeforeEach
    void setUp() {
        TenantContext.set(1L);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    // ---------------------------------------------------------------- helpers

    private static WmsWarehouse warehouse() {
        WmsWarehouse w = new WmsWarehouse();
        w.setId(10L);
        w.setTenantId(1L);
        w.setStatus(WmsConstants.LOC_ACTIVE);
        return w;
    }

    private static WmsLocation location(Long id, Long warehouseId, String status) {
        WmsLocation l = new WmsLocation();
        l.setId(id);
        l.setWarehouseId(warehouseId);
        l.setStatus(status);
        return l;
    }

    private static WmsItem item(Long id) {
        WmsItem i = new WmsItem();
        i.setId(id);
        i.setTenantId(1L);
        return i;
    }

    private static WmsStockCount count(Long id, String status, Long scopeLoc, Long scopeItem) {
        WmsStockCount c = new WmsStockCount();
        c.setId(id);
        c.setTenantId(1L);
        c.setCountNo("SC20261229-0001");
        c.setWarehouseId(10L);
        c.setScopeLocationId(scopeLoc);
        c.setScopeItemId(scopeItem);
        c.setStatus(status);
        return c;
    }

    private static WmsStockCountLine line(Long id, Long countId, int lineNo, Long locId, Long itemId,
                                          String book, String actual, String diff) {
        WmsStockCountLine l = new WmsStockCountLine();
        l.setId(id);
        l.setTenantId(1L);
        l.setCountId(countId);
        l.setLineNo(lineNo);
        l.setLocationId(locId);
        l.setItemId(itemId);
        l.setBookQty(new BigDecimal(book));
        l.setActualQty(actual == null ? null : new BigDecimal(actual));
        l.setDiffQty(diff == null ? null : new BigDecimal(diff));
        return l;
    }

    private static WmsInventory inventory(Long locId, Long itemId, String qty) {
        WmsInventory inv = new WmsInventory();
        inv.setWarehouseId(10L);
        inv.setLocationId(locId);
        inv.setItemId(itemId);
        inv.setQty(new BigDecimal(qty));
        inv.setLockedQty(BigDecimal.ZERO);
        return inv;
    }

    private static StockCountDtos.CreateStockCountRequest createReq(Long scopeLoc, Long scopeItem) {
        StockCountDtos.CreateStockCountRequest req = new StockCountDtos.CreateStockCountRequest();
        req.setWarehouseId(10L);
        req.setScopeLocationId(scopeLoc);
        req.setScopeItemId(scopeItem);
        req.setRemark("月末盘点");
        return req;
    }

    private void stubCreateInsert() {
        doAnswer(inv -> {
            WmsStockCount c = inv.getArgument(0);
            c.setId(700L);
            return 1;
        }).when(mapper).insert(any(WmsStockCount.class));
        when(numberGenerator.generate(WmsConstants.NO_COUNT)).thenReturn("SC20261229-0001");
    }

    private void assertCode(Runnable action, WmsErrorCode expected) {
        assertThatThrownBy(action::run)
                .isInstanceOf(WmsException.class)
                .satisfies(e -> assertThat(((WmsException) e).getErrorCode()).isEqualTo(expected));
    }

    // ---------------------------------------------------------------- create

    @Test
    @DisplayName("创建：生成 SC 单号、DRAFT，并校验范围库位/货品")
    void createGeneratesNoAndValidatesScope() {
        when(warehouseMapper.selectById(10L)).thenReturn(warehouse());
        when(locationMapper.selectById(101L)).thenReturn(location(101L, 10L, WmsConstants.LOC_ACTIVE));
        when(itemMapper.selectById(501L)).thenReturn(item(501L));
        stubCreateInsert();

        StockCountDtos.StockCountVO vo = service.create(createReq(101L, 501L));

        assertThat(vo.getCountNo()).isEqualTo("SC20261229-0001");
        assertThat(vo.getStatus()).isEqualTo(WmsConstants.COUNT_DRAFT);
        assertThat(vo.getId()).isEqualTo(700L);
        assertThat(vo.getScopeLocationId()).isEqualTo(101L);
        assertThat(vo.getScopeItemId()).isEqualTo(501L);
        ArgumentCaptor<WmsStockCount> cap = ArgumentCaptor.forClass(WmsStockCount.class);
        verify(mapper).insert(cap.capture());
        assertThat(cap.getValue().getStatus()).isEqualTo(WmsConstants.COUNT_DRAFT);
        assertThat(cap.getValue().getTenantId()).isEqualTo(1L);
        assertThat(cap.getValue().getCountNo()).isEqualTo("SC20261229-0001");
    }

    @Test
    @DisplayName("创建：仓库不存在 50001；范围库位不存在/跨仓/非 ACTIVE 或范围货品不存在 → STOCK_COUNT_SCOPE_INVALID")
    void createRejectsInvalidScope() {
        when(warehouseMapper.selectById(10L)).thenReturn(null);
        assertThatThrownBy(() -> service.create(createReq(null, null)))
                .isInstanceOf(WarehouseNotFoundException.class);

        lenient().when(warehouseMapper.selectById(10L)).thenReturn(warehouse());

        // 范围库位不存在
        when(locationMapper.selectById(101L)).thenReturn(null);
        assertCode(() -> service.create(createReq(101L, null)), WmsErrorCode.STOCK_COUNT_SCOPE_INVALID);

        // 范围库位跨仓
        lenient().when(locationMapper.selectById(101L)).thenReturn(location(101L, 99L, WmsConstants.LOC_ACTIVE));
        assertCode(() -> service.create(createReq(101L, null)), WmsErrorCode.STOCK_COUNT_SCOPE_INVALID);

        // 范围库位非 ACTIVE
        lenient().when(locationMapper.selectById(101L)).thenReturn(location(101L, 10L, WmsConstants.LOC_FROZEN));
        assertCode(() -> service.create(createReq(101L, null)), WmsErrorCode.STOCK_COUNT_SCOPE_INVALID);

        // 范围货品不存在
        when(itemMapper.selectById(502L)).thenReturn(null);
        assertCode(() -> service.create(createReq(null, 502L)), WmsErrorCode.STOCK_COUNT_SCOPE_INVALID);
        verify(mapper, never()).insert(any(WmsStockCount.class));
    }

    // ----------------------------------------------------------------- start

    @Test
    @DisplayName("start：仅 DRAFT，按 qty>0 快照生成行（book_qty=qty、line_no 连续、actual/diff 空）")
    void startSnapshotsInventory() {
        WmsStockCount c = count(700L, WmsConstants.COUNT_DRAFT, null, null);
        when(mapper.selectById(700L)).thenReturn(c);
        when(inventoryMapper.selectList(any())).thenReturn(List.of(
                inventory(101L, 501L, "50"), inventory(102L, 502L, "20")));

        StockCountDtos.StockCountVO vo = service.start(700L);

        ArgumentCaptor<WmsStockCountLine> cap = ArgumentCaptor.forClass(WmsStockCountLine.class);
        verify(mapper, times(2)).insertLine(cap.capture());
        List<WmsStockCountLine> lines = cap.getAllValues();
        assertThat(lines).extracting(WmsStockCountLine::getLineNo).containsExactly(1, 2);
        assertThat(lines).extracting(WmsStockCountLine::getLocationId).containsExactly(101L, 102L);
        assertThat(lines).extracting(WmsStockCountLine::getItemId).containsExactly(501L, 502L);
        assertThat(lines.get(0).getBookQty()).isEqualByComparingTo("50");
        assertThat(lines.get(1).getBookQty()).isEqualByComparingTo("20");
        assertThat(lines).allMatch(l -> l.getActualQty() == null && l.getDiffQty() == null
                && l.getTenantId().equals(1L) && l.getCountId().equals(700L));

        assertThat(c.getStatus()).isEqualTo(WmsConstants.COUNT_COUNTING);
        assertThat(c.getStartedAt()).isNotNull();
        assertThat(vo.getStatus()).isEqualTo(WmsConstants.COUNT_COUNTING);
        assertThat(vo.getLines()).hasSize(2);
        verify(mapper).updateById(c);
    }

    @Test
    @DisplayName("start：无库存行 → STOCK_COUNT_NO_LINES 且状态仍 DRAFT")
    void startRejectsEmptySnapshot() {
        WmsStockCount c = count(700L, WmsConstants.COUNT_DRAFT, null, null);
        when(mapper.selectById(700L)).thenReturn(c);
        when(inventoryMapper.selectList(any())).thenReturn(List.of());

        assertCode(() -> service.start(700L), WmsErrorCode.STOCK_COUNT_NO_LINES);

        assertThat(c.getStatus()).isEqualTo(WmsConstants.COUNT_DRAFT);
        verify(mapper, never()).insertLine(any());
        verify(mapper, never()).updateById(any(WmsStockCount.class));
    }

    @Test
    @DisplayName("start：非 DRAFT 拒绝 50015")
    void startRejectsNonDraft() {
        when(mapper.selectById(700L)).thenReturn(count(700L, WmsConstants.COUNT_COUNTING, null, null));
        assertThatThrownBy(() -> service.start(700L)).isInstanceOf(IllegalNoteStateException.class);
        verifyNoInteractions(inventoryMapper);
    }

    // --------------------------------------------------------------- addLine

    @Test
    @DisplayName("addLine：仅 COUNTING；book_qty=0、line_no=max+1、actual 可空")
    void addLineComplementary() {
        WmsStockCount c = count(700L, WmsConstants.COUNT_COUNTING, null, null);
        when(mapper.selectById(700L)).thenReturn(c);
        when(locationMapper.selectById(103L)).thenReturn(location(103L, 10L, WmsConstants.LOC_ACTIVE));
        when(itemMapper.selectById(503L)).thenReturn(item(503L));
        when(mapper.selectLinesByCountId(700L)).thenReturn(new ArrayList<>(
                List.of(line(1L, 700L, 1, 101L, 501L, "50", null, null))));
        when(mapper.nextMaxLineNo(700L)).thenReturn(1);

        StockCountDtos.AddCountLineRequest req = new StockCountDtos.AddCountLineRequest();
        req.setLocationId(103L);
        req.setItemId(503L);
        req.setActualQty(new BigDecimal("3"));
        req.setRemark("盘盈");

        StockCountDtos.StockCountVO vo = service.addLine(700L, req);

        ArgumentCaptor<WmsStockCountLine> cap = ArgumentCaptor.forClass(WmsStockCountLine.class);
        verify(mapper).insertLine(cap.capture());
        WmsStockCountLine added = cap.getValue();
        assertThat(added.getLineNo()).isEqualTo(2);
        assertThat(added.getLocationId()).isEqualTo(103L);
        assertThat(added.getItemId()).isEqualTo(503L);
        assertThat(added.getBookQty()).isEqualByComparingTo("0");
        assertThat(added.getActualQty()).isEqualByComparingTo("3");
        assertThat(added.getDiffQty()).isNull();
        assertThat(added.getRemark()).isEqualTo("盘盈");
        assertThat(added.getTenantId()).isEqualTo(1L);
        assertThat(vo.getLines()).hasSize(2);
    }

    @Test
    @DisplayName("addLine：重复 (loc,item) → DUPLICATE_LINE；超范围/跨仓/非 ACTIVE/货品不存在 → SCOPE_INVALID；非 COUNTING → 50015")
    void addLineRejections() {
        // 重复行
        WmsStockCount c = count(700L, WmsConstants.COUNT_COUNTING, null, null);
        lenient().when(mapper.selectById(700L)).thenReturn(c);
        lenient().when(locationMapper.selectById(101L)).thenReturn(location(101L, 10L, WmsConstants.LOC_ACTIVE));
        lenient().when(itemMapper.selectById(501L)).thenReturn(item(501L));
        lenient().when(mapper.selectLinesByCountId(700L)).thenReturn(
                List.of(line(1L, 700L, 1, 101L, 501L, "50", null, null)));
        StockCountDtos.AddCountLineRequest dup = new StockCountDtos.AddCountLineRequest();
        dup.setLocationId(101L);
        dup.setItemId(501L);
        assertCode(() -> service.addLine(700L, dup), WmsErrorCode.STOCK_COUNT_DUPLICATE_LINE);

        // 超出 scopeItem
        WmsStockCount scopedCount = count(701L, WmsConstants.COUNT_COUNTING, null, 501L);
        lenient().when(mapper.selectById(701L)).thenReturn(scopedCount);
        lenient().when(itemMapper.selectById(502L)).thenReturn(item(502L));
        lenient().when(locationMapper.selectById(102L)).thenReturn(location(102L, 10L, WmsConstants.LOC_ACTIVE));
        lenient().when(mapper.selectLinesByCountId(701L)).thenReturn(List.of());
        StockCountDtos.AddCountLineRequest outScope = new StockCountDtos.AddCountLineRequest();
        outScope.setLocationId(102L);
        outScope.setItemId(502L);
        assertCode(() -> service.addLine(701L, outScope), WmsErrorCode.STOCK_COUNT_SCOPE_INVALID);

        // 超出 scopeLocation
        WmsStockCount scopedLoc = count(702L, WmsConstants.COUNT_COUNTING, 101L, null);
        lenient().when(mapper.selectById(702L)).thenReturn(scopedLoc);
        lenient().when(mapper.selectLinesByCountId(702L)).thenReturn(List.of());
        assertCode(() -> service.addLine(702L, outScope), WmsErrorCode.STOCK_COUNT_SCOPE_INVALID);

        // 库位非 ACTIVE
        lenient().when(locationMapper.selectById(103L)).thenReturn(location(103L, 10L, WmsConstants.LOC_DISABLED));
        lenient().when(itemMapper.selectById(503L)).thenReturn(item(503L));
        StockCountDtos.AddCountLineRequest badLoc = new StockCountDtos.AddCountLineRequest();
        badLoc.setLocationId(103L);
        badLoc.setItemId(503L);
        assertCode(() -> service.addLine(700L, badLoc), WmsErrorCode.STOCK_COUNT_SCOPE_INVALID);

        // 库位跨仓
        lenient().when(locationMapper.selectById(103L)).thenReturn(location(103L, 99L, WmsConstants.LOC_ACTIVE));
        assertCode(() -> service.addLine(700L, badLoc), WmsErrorCode.STOCK_COUNT_SCOPE_INVALID);

        // 货品不存在
        lenient().when(locationMapper.selectById(103L)).thenReturn(location(103L, 10L, WmsConstants.LOC_ACTIVE));
        lenient().when(itemMapper.selectById(503L)).thenReturn(null);
        assertCode(() -> service.addLine(700L, badLoc), WmsErrorCode.STOCK_COUNT_SCOPE_INVALID);

        // 非 COUNTING
        lenient().when(mapper.selectById(703L)).thenReturn(count(703L, WmsConstants.COUNT_DRAFT, null, null));
        assertThatThrownBy(() -> service.addLine(703L, badLoc)).isInstanceOf(IllegalNoteStateException.class);
        verify(mapper, never()).insertLine(any());
    }

    // ------------------------------------------------------------ updateLine

    @Test
    @DisplayName("updateLine：仅 COUNTING；行不属于该单 → LINE_NOT_FOUND；写 actual/remark 不写 diff")
    void updateLineRecordsActual() {
        WmsStockCount c = count(700L, WmsConstants.COUNT_COUNTING, null, null);
        when(mapper.selectById(700L)).thenReturn(c);
        WmsStockCountLine l1 = line(11L, 700L, 1, 101L, 501L, "50", null, null);
        when(mapper.selectLinesByCountId(700L)).thenReturn(new ArrayList<>(List.of(l1)));

        StockCountDtos.UpdateCountLineRequest req = new StockCountDtos.UpdateCountLineRequest();
        req.setActualQty(new BigDecimal("48"));
        req.setRemark("少 2 件");

        StockCountDtos.StockCountVO vo = service.updateLine(700L, 11L, req);

        assertThat(l1.getActualQty()).isEqualByComparingTo("48");
        assertThat(l1.getDiffQty()).isNull();
        assertThat(l1.getRemark()).isEqualTo("少 2 件");
        verify(mapper).updateLineById(l1);
        assertThat(vo.getLines().get(0).getActualQty()).isEqualByComparingTo("48");

        // 不属于该单的行
        lenient().when(mapper.selectLinesByCountId(700L)).thenReturn(List.of(l1));
        assertCode(() -> service.updateLine(700L, 999L, req), WmsErrorCode.STOCK_COUNT_LINE_NOT_FOUND);

        // 非 COUNTING
        lenient().when(mapper.selectById(701L)).thenReturn(count(701L, WmsConstants.COUNT_SUBMITTED, null, null));
        assertThatThrownBy(() -> service.updateLine(701L, 11L, req))
                .isInstanceOf(IllegalNoteStateException.class);
    }

    // ---------------------------------------------------------------- submit

    @Test
    @DisplayName("submit：仅 COUNTING；全部录入后 diff=actual-book（正/负/零）并置 SUBMITTED")
    void submitComputesDiff() {
        WmsStockCount c = count(700L, WmsConstants.COUNT_COUNTING, null, null);
        when(mapper.selectById(700L)).thenReturn(c);
        WmsStockCountLine l1 = line(11L, 700L, 1, 101L, 501L, "50", "48", null);
        WmsStockCountLine l2 = line(12L, 700L, 2, 102L, 502L, "20", "25", null);
        WmsStockCountLine l3 = line(13L, 700L, 3, 103L, 503L, "5", "5", null);
        when(mapper.selectLinesByCountId(700L)).thenReturn(new ArrayList<>(List.of(l1, l2, l3)));

        StockCountDtos.StockCountVO vo = service.submit(700L);

        assertThat(l1.getDiffQty()).isEqualByComparingTo("-2");
        assertThat(l2.getDiffQty()).isEqualByComparingTo("5");
        assertThat(l3.getDiffQty()).isEqualByComparingTo("0");
        verify(mapper, times(3)).updateLineById(any());
        assertThat(c.getStatus()).isEqualTo(WmsConstants.COUNT_SUBMITTED);
        assertThat(c.getSubmittedAt()).isNotNull();
        assertThat(vo.getStatus()).isEqualTo(WmsConstants.COUNT_SUBMITTED);
        verify(mapper).updateById(c);
    }

    @Test
    @DisplayName("submit：有未录实行 → UNCOUNTED；空行 → NO_LINES；状态不变")
    void submitRejectsUncountedOrEmpty() {
        WmsStockCount c = count(700L, WmsConstants.COUNT_COUNTING, null, null);
        when(mapper.selectById(700L)).thenReturn(c);
        when(mapper.selectLinesByCountId(700L)).thenReturn(
                List.of(line(11L, 700L, 1, 101L, 501L, "50", null, null)));
        assertCode(() -> service.submit(700L), WmsErrorCode.STOCK_COUNT_UNCOUNTED);
        assertThat(c.getStatus()).isEqualTo(WmsConstants.COUNT_COUNTING);
        verify(mapper, never()).updateById(any(WmsStockCount.class));

        when(mapper.selectLinesByCountId(700L)).thenReturn(List.of());
        assertCode(() -> service.submit(700L), WmsErrorCode.STOCK_COUNT_NO_LINES);
        verify(mapper, never()).updateLineById(any());
    }

    // ---------------------------------------------------------------- adjust

    @Test
    @DisplayName("adjust：仅 SUBMITTED；对差异非 0 行 adjustDelta、置 ADJUSTED、发 wms.count.adjusted")
    void adjustAppliesDiffAndPublishesEvent() {
        WmsStockCount c = count(700L, WmsConstants.COUNT_SUBMITTED, null, null);
        when(mapper.selectById(700L)).thenReturn(c);
        WmsStockCountLine l1 = line(11L, 700L, 1, 101L, 501L, "50", "48", "-2");
        WmsStockCountLine l2 = line(12L, 700L, 2, 102L, 502L, "20", "25", "5");
        WmsStockCountLine l3 = line(13L, 700L, 3, 103L, 503L, "5", "5", "0");
        when(mapper.selectLinesByCountId(700L)).thenReturn(List.of(l1, l2, l3));

        StockCountDtos.StockCountVO vo = service.adjust(700L);

        var order = inOrder(inventoryService);
        order.verify(inventoryService).adjustDelta(10L, 101L, 501L, new BigDecimal("-2"));
        order.verify(inventoryService).adjustDelta(10L, 102L, 502L, new BigDecimal("5"));
        verify(inventoryService, never()).adjustDelta(eq(10L), eq(103L), eq(503L), any());

        assertThat(c.getStatus()).isEqualTo(WmsConstants.COUNT_ADJUSTED);
        assertThat(c.getAdjustedAt()).isNotNull();
        assertThat(vo.getStatus()).isEqualTo(WmsConstants.COUNT_ADJUSTED);
        verify(mapper).updateById(c);

        ArgumentCaptor<DomainEvent> evtCap = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus).publish(evtCap.capture());
        assertThat(evtCap.getValue()).isInstanceOf(WmsOperationEvent.CountAdjusted.class);
        WmsOperationEvent.CountAdjusted evt = (WmsOperationEvent.CountAdjusted) evtCap.getValue();
        assertThat(evt.eventType()).isEqualTo(WmsOperationEvent.COUNT_ADJUSTED);
        assertThat(evt.tenantId()).isEqualTo(1L);
        assertThat(evt.aggregateId()).isEqualTo("700");
        assertThat(evt.getWarehouseId()).isEqualTo(10L);
        assertThat(evt.getDiffLineCount()).isEqualTo(2);
        assertThat(evt.getTotalDiffQty()).isEqualByComparingTo("3");
    }

    @Test
    @DisplayName("adjust：全部差异为 0 → NO_DIFF；不改库存/状态不发事件")
    void adjustRejectsNoDiff() {
        WmsStockCount c = count(700L, WmsConstants.COUNT_SUBMITTED, null, null);
        when(mapper.selectById(700L)).thenReturn(c);
        when(mapper.selectLinesByCountId(700L)).thenReturn(
                List.of(line(11L, 700L, 1, 101L, 501L, "50", "50", "0")));

        assertCode(() -> service.adjust(700L), WmsErrorCode.STOCK_COUNT_NO_DIFF);

        assertThat(c.getStatus()).isEqualTo(WmsConstants.COUNT_SUBMITTED);
        verifyNoInteractions(inventoryService, eventBus);
        verify(mapper, never()).updateById(any(WmsStockCount.class));
    }

    // ----------------------------------------------------------------- close

    @Test
    @DisplayName("close：仅 SUBMITTED；有差异 → HAS_DIFF；全零 → CLOSED 且不动库存不发事件")
    void closeOnlyWhenZeroDiff() {
        WmsStockCount c = count(700L, WmsConstants.COUNT_SUBMITTED, null, null);
        when(mapper.selectById(700L)).thenReturn(c);
        when(mapper.selectLinesByCountId(700L)).thenReturn(
                List.of(line(11L, 700L, 1, 101L, 501L, "50", "48", "-2")));
        assertCode(() -> service.close(700L), WmsErrorCode.STOCK_COUNT_HAS_DIFF);
        assertThat(c.getStatus()).isEqualTo(WmsConstants.COUNT_SUBMITTED);
        verify(mapper, never()).updateById(any(WmsStockCount.class));

        when(mapper.selectLinesByCountId(700L)).thenReturn(
                List.of(line(11L, 700L, 1, 101L, 501L, "50", "50", "0")));
        StockCountDtos.StockCountVO vo = service.close(700L);
        assertThat(c.getStatus()).isEqualTo(WmsConstants.COUNT_CLOSED);
        assertThat(c.getClosedAt()).isNotNull();
        assertThat(vo.getStatus()).isEqualTo(WmsConstants.COUNT_CLOSED);
        verify(mapper).updateById(c);
        verifyNoInteractions(inventoryService, eventBus);
    }

    // ---------------------------------------------------------------- cancel

    @Test
    @DisplayName("cancel：DRAFT/COUNTING 可取消；SUBMITTED/ADJUSTED/CLOSED 拒绝")
    void cancelBoundaries() {
        WmsStockCount draft = count(700L, WmsConstants.COUNT_DRAFT, null, null);
        when(mapper.selectById(700L)).thenReturn(draft);
        StockCountDtos.StockCountVO vo = service.cancel(700L);
        assertThat(draft.getStatus()).isEqualTo(WmsConstants.COUNT_CANCELLED);
        assertThat(draft.getCancelledAt()).isNotNull();
        assertThat(vo.getStatus()).isEqualTo(WmsConstants.COUNT_CANCELLED);
        verify(mapper).updateById(draft);

        lenient().when(mapper.selectById(701L)).thenReturn(count(701L, WmsConstants.COUNT_COUNTING, null, null));
        assertThat(service.cancel(701L).getStatus()).isEqualTo(WmsConstants.COUNT_CANCELLED);

        for (String st : List.of(WmsConstants.COUNT_SUBMITTED, WmsConstants.COUNT_ADJUSTED,
                WmsConstants.COUNT_CLOSED, WmsConstants.COUNT_CANCELLED)) {
            lenient().when(mapper.selectById(702L)).thenReturn(count(702L, st, null, null));
            assertThatThrownBy(() -> service.cancel(702L)).isInstanceOf(IllegalNoteStateException.class);
        }
        verifyNoInteractions(inventoryService, eventBus);
    }

    // --------------------------------------------------------- status guards

    @Test
    @DisplayName("非对应状态动作（DRAFT 直接 submit/adjust/close；COUNTING 直接 adjust）→ 50015")
    void wrongStateActionsRejected() {
        lenient().when(mapper.selectById(700L)).thenReturn(count(700L, WmsConstants.COUNT_DRAFT, null, null));
        assertThatThrownBy(() -> service.submit(700L)).isInstanceOf(IllegalNoteStateException.class);
        assertThatThrownBy(() -> service.adjust(700L)).isInstanceOf(IllegalNoteStateException.class);
        assertThatThrownBy(() -> service.close(700L)).isInstanceOf(IllegalNoteStateException.class);

        lenient().when(mapper.selectById(701L)).thenReturn(count(701L, WmsConstants.COUNT_COUNTING, null, null));
        assertThatThrownBy(() -> service.adjust(701L)).isInstanceOf(IllegalNoteStateException.class);
        assertThatThrownBy(() -> service.close(701L)).isInstanceOf(IllegalNoteStateException.class);
        verifyNoInteractions(inventoryService, eventBus, inventoryMapper);
        verify(mapper, never()).updateById(any(WmsStockCount.class));
    }

    @Test
    @DisplayName("盘点单不存在 → STOCK_COUNT_NOT_FOUND")
    void notFound() {
        when(mapper.selectById(anyLong())).thenReturn(null);
        assertCode(() -> service.start(999L), WmsErrorCode.STOCK_COUNT_NOT_FOUND);
        assertCode(() -> service.submit(999L), WmsErrorCode.STOCK_COUNT_NOT_FOUND);
    }
}
