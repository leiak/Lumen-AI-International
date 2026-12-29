package com.lumen.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lumen.common.tenant.TenantContext;
import com.lumen.wms.WmsConstants;
import com.lumen.wms.dto.CreateOutboundNoteRequest;
import com.lumen.wms.dto.MoveDtos;
import com.lumen.wms.dto.OutboundLineDto;
import com.lumen.wms.dto.PickWaveDtos;
import com.lumen.wms.dto.StockCountDtos;
import com.lumen.wms.entity.WmsOutboundNote;
import com.lumen.wms.error.WmsErrorCode;
import com.lumen.wms.exception.InsufficientInventoryException;
import com.lumen.wms.exception.WmsException;
import com.lumen.wms.service.InventoryMoveService;
import com.lumen.wms.service.OutboundService;
import com.lumen.wms.service.PickWaveService;
import com.lumen.wms.service.StockCountService;
import com.lumen.wms.service.WmsInventoryService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 4.54 — WMS 库内作业（移库 / 盘点 / 波次拣货）端到端 IT（真实库 + 真实 outbox）.
 */
@DisplayName("WMS Operations Flow IT (4.54)")
@TestPropertySource(properties = "lumen.outbox.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class WmsOperationsFlowIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final long WH = 954001L;
    private static final long LOC_A = 954101L;
    private static final long LOC_B = 954102L;
    private static final long LOC_C = 954103L;
    private static final long ITEM_1 = 954201L;
    private static final long ITEM_2 = 954202L;
    private static final String SUFFIX = UUID.randomUUID().toString().substring(0, 8);

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper om;
    @Autowired private WmsInventoryService inventoryService;
    @Autowired private OutboundService outboundService;
    @Autowired private InventoryMoveService moveService;
    @Autowired private StockCountService stockCountService;
    @Autowired private PickWaveService pickWaveService;

    private long baselineOutboxId;

    @BeforeEach
    void setUp() {
        TenantContext.set(TENANT);
        cleanup();
        Long max = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM t_event_outbox", Long.class);
        baselineOutboxId = max == null ? 0L : max;
        resetOutThreshold();
    }

    @AfterEach
    void tearDown() {
        cleanup();
        jdbc.update("DELETE FROM t_event_outbox WHERE id > ?", baselineOutboxId);
        TenantContext.clear();
    }

    // ------------------------------------------------------------------ move

    @Test
    @DisplayName("移库：DRAFT 执行→A 100→70、B 0→30，outbox wms.move.completed DONE；超可用量失败回滚")
    void moveAtomicallyTransfersInventory() throws Exception {
        seedMasterData();
        inventoryService.getOrInit(WH, LOC_A, ITEM_1);
        inventoryService.addQty(WH, LOC_A, ITEM_1, new BigDecimal("100"));

        MoveDtos.MoveOrderVO created = moveService.create(moveReq("30"));
        assertThat(created.getStatus()).isEqualTo("DRAFT");
        assertThat(created.getLines()).hasSize(1);

        MoveDtos.MoveOrderVO executed = moveService.execute(created.getId());
        assertThat(executed.getStatus()).isEqualTo("DONE");
        assertThat(executed.getExecutedAt()).isNotNull();
        assertThat(inventoryService.get(WH, LOC_A, ITEM_1).getQty()).isEqualByComparingTo("70");
        assertThat(inventoryService.get(WH, LOC_B, ITEM_1).getQty()).isEqualByComparingTo("30");

        awaitOutboxSettled(1);
        assertThat(outboxCount("wms.move.completed", "DONE")).isEqualTo(1);
        assertThat(outboxCount("wms.move.completed", "DEAD_LETTER")).isZero();
        String payload = jdbc.queryForObject(
                "SELECT payload FROM t_event_outbox WHERE id>? AND event_type='wms.move.completed' "
                        + "ORDER BY id DESC LIMIT 1", String.class, baselineOutboxId);
        JsonNode json = om.readTree(payload);
        assertThat(json.get("lineCount").asInt()).isEqualTo(1);
        assertThat(json.get("totalQty").decimalValue()).isEqualByComparingTo("30");
        assertThat(json.get("warehouseId").asLong()).isEqualTo(WH);

        // 超可用量（仅 70）：抛 InsufficientInventoryException，事务回滚，状态仍 DRAFT，两侧库存不变
        MoveDtos.MoveOrderVO tooMuch = moveService.create(moveReq("100"));
        assertThatThrownBy(() -> moveService.execute(tooMuch.getId()))
                .isInstanceOf(InsufficientInventoryException.class);
        assertThat(moveService.getById(tooMuch.getId()).getStatus()).isEqualTo("DRAFT");
        assertThat(inventoryService.get(WH, LOC_A, ITEM_1).getQty()).isEqualByComparingTo("70");
        assertThat(inventoryService.get(WH, LOC_B, ITEM_1).getQty()).isEqualByComparingTo("30");
    }

    // ------------------------------------------------------------ stock count

    @Test
    @DisplayName("盘点：快照2行→补盘盈行→录数→提交差异 -2/+5/+3→close被拒→adjust 落账+outbox；零差异 close")
    void stockCountSnapshotAdjustAndZeroDiffClose() throws Exception {
        seedMasterData();
        inventoryService.getOrInit(WH, LOC_A, ITEM_1);
        inventoryService.addQty(WH, LOC_A, ITEM_1, new BigDecimal("50"));
        inventoryService.getOrInit(WH, LOC_B, ITEM_2);
        inventoryService.addQty(WH, LOC_B, ITEM_2, new BigDecimal("20"));

        StockCountDtos.CreateStockCountRequest creq = new StockCountDtos.CreateStockCountRequest();
        creq.setWarehouseId(WH);
        creq.setRemark("月度盘点");
        StockCountDtos.StockCountVO created = stockCountService.create(creq);
        assertThat(created.getStatus()).isEqualTo("DRAFT");

        StockCountDtos.StockCountVO started = stockCountService.start(created.getId());
        assertThat(started.getStatus()).isEqualTo("COUNTING");
        assertThat(started.getLines()).hasSize(2);
        assertThat(started.getLines()).extracting(StockCountDtos.StockCountLineVO::getBookQty)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("50"), new BigDecimal("20"));

        // 补盘盈行 LOC_C, ITEM_2：book=0, actual=3
        StockCountDtos.AddCountLineRequest add = new StockCountDtos.AddCountLineRequest();
        add.setLocationId(LOC_C);
        add.setItemId(ITEM_2);
        add.setActualQty(new BigDecimal("3"));
        add.setRemark("盘盈");
        StockCountDtos.StockCountVO withThird = stockCountService.addLine(created.getId(), add);
        assertThat(withThird.getLines()).hasSize(3);

        List<StockCountDtos.StockCountLineVO> lines = stockCountService.getDetail(created.getId()).getLines();
        StockCountDtos.StockCountLineVO lineA = findLine(lines, LOC_A, ITEM_1);
        StockCountDtos.StockCountLineVO lineB = findLine(lines, LOC_B, ITEM_2);
        StockCountDtos.StockCountLineVO lineC = findLine(lines, LOC_C, ITEM_2);
        stockCountService.updateLine(created.getId(), lineA.getId(), updateReq("48"));
        stockCountService.updateLine(created.getId(), lineB.getId(), updateReq("25"));

        StockCountDtos.StockCountVO submitted = stockCountService.submit(created.getId());
        assertThat(submitted.getStatus()).isEqualTo("SUBMITTED");
        List<StockCountDtos.StockCountLineVO> subLines = submitted.getLines();
        assertThat(findLine(subLines, LOC_A, ITEM_1).getDiffQty()).isEqualByComparingTo("-2");
        assertThat(findLine(subLines, LOC_B, ITEM_2).getDiffQty()).isEqualByComparingTo("5");
        assertThat(findLine(subLines, LOC_C, ITEM_2).getDiffQty()).isEqualByComparingTo("3");

        // 有差异 → close 被拒
        assertThatThrownBy(() -> stockCountService.close(created.getId()))
                .isInstanceOf(WmsException.class)
                .satisfies(e -> assertThat(((WmsException) e).getErrorCode())
                        .isEqualTo(WmsErrorCode.STOCK_COUNT_HAS_DIFF));

        StockCountDtos.StockCountVO adjusted = stockCountService.adjust(created.getId());
        assertThat(adjusted.getStatus()).isEqualTo("ADJUSTED");
        assertThat(adjusted.getAdjustedAt()).isNotNull();
        assertThat(inventoryService.get(WH, LOC_A, ITEM_1).getQty()).isEqualByComparingTo("48");
        assertThat(inventoryService.get(WH, LOC_B, ITEM_2).getQty()).isEqualByComparingTo("25");
        assertThat(inventoryService.get(WH, LOC_C, ITEM_2).getQty()).isEqualByComparingTo("3");

        awaitOutboxSettled(1);
        assertThat(outboxCount("wms.count.adjusted", "DONE")).isEqualTo(1);
        assertThat(outboxCount("wms.count.adjusted", "DEAD_LETTER")).isZero();
        String payload = jdbc.queryForObject(
                "SELECT payload FROM t_event_outbox WHERE id>? AND event_type='wms.count.adjusted' "
                        + "ORDER BY id DESC LIMIT 1", String.class, baselineOutboxId);
        JsonNode json = om.readTree(payload);
        assertThat(json.get("diffLineCount").asInt()).isEqualTo(3);
        assertThat(json.get("totalDiffQty").decimalValue()).isEqualByComparingTo("6");
        assertThat(json.get("warehouseId").asLong()).isEqualTo(WH);

        // 零差异盘点：LOC_A/ITEM_1 现有 48 → 实盘 48 → submit diff 0 → adjust 被拒 → close 成功
        StockCountDtos.CreateStockCountRequest creq2 = new StockCountDtos.CreateStockCountRequest();
        creq2.setWarehouseId(WH);
        creq2.setScopeLocationId(LOC_A);
        creq2.setScopeItemId(ITEM_1);
        creq2.setRemark("抽盘");
        StockCountDtos.StockCountVO c2 = stockCountService.create(creq2);
        StockCountDtos.StockCountVO s2 = stockCountService.start(c2.getId());
        assertThat(s2.getLines()).hasSize(1);
        StockCountDtos.StockCountLineVO l2 = s2.getLines().get(0);
        stockCountService.updateLine(c2.getId(), l2.getId(), updateReq("48"));
        stockCountService.submit(c2.getId());
        assertThatThrownBy(() -> stockCountService.adjust(c2.getId()))
                .isInstanceOf(WmsException.class)
                .satisfies(e -> assertThat(((WmsException) e).getErrorCode())
                        .isEqualTo(WmsErrorCode.STOCK_COUNT_NO_DIFF));
        StockCountDtos.StockCountVO closed = stockCountService.close(c2.getId());
        assertThat(closed.getStatus()).isEqualTo("CLOSED");
        assertThat(closed.getClosedAt()).isNotNull();
        assertThat(inventoryService.get(WH, LOC_A, ITEM_1).getQty()).isEqualByComparingTo("48");
        assertThat(outboxCount("wms.count.adjusted", "DONE")).isEqualTo(1);
    }

    // -------------------------------------------------------------- pick wave

    @Test
    @DisplayName("波次：2 张 PICKING 出库单→建任务→部分拣→拣完 REVIEW+COMPLETED+outbox；取消后可重建")
    void pickWaveMultiNoteFlowAndCancelRecreate() throws Exception {
        seedMasterData();
        inventoryService.getOrInit(WH, LOC_A, ITEM_1);
        inventoryService.addQty(WH, LOC_A, ITEM_1, new BigDecimal("100"));
        inventoryService.getOrInit(WH, LOC_B, ITEM_2);
        inventoryService.addQty(WH, LOC_B, ITEM_2, new BigDecimal("100"));

        WmsOutboundNote note1 = pickingNote("OUT-IT-W1-" + SUFFIX, ITEM_1, "10", LOC_A);
        WmsOutboundNote note2 = pickingNote("OUT-IT-W2-" + SUFFIX, ITEM_2, "6", LOC_B);

        PickWaveDtos.CreateWaveRequest wreq = new PickWaveDtos.CreateWaveRequest();
        wreq.setWarehouseId(WH);
        wreq.setNoteIds(List.of(note1.getId(), note2.getId()));
        wreq.setRemark("早班波次");
        PickWaveDtos.PickWaveVO wave = pickWaveService.create(wreq);
        assertThat(wave.getStatus()).isEqualTo(WmsConstants.WAVE_PENDING);
        assertThat(wave.getTaskCount()).isEqualTo(2);
        assertThat(wave.getTasks()).hasSize(2);
        assertThat(wave.getTasks()).extracting(PickWaveDtos.PickTaskVO::getQty)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("10"), new BigDecimal("6"));
        Long task1 = wave.getTasks().get(0).getId();
        Long task2 = wave.getTasks().get(1).getId();

        // 部分拣 4
        PickWaveDtos.PickWaveVO partial = pickWaveService.pickTask(wave.getId(), task1, pickReq("4"));
        assertThat(partial.getStatus()).isEqualTo(WmsConstants.WAVE_PICKING);
        assertThat(partial.getTasks().get(0).getStatus()).isEqualTo(WmsConstants.TASK_PICKING);
        assertThat(partial.getTasks().get(0).getPickedQty()).isEqualByComparingTo("4");
        assertThat(outboundService.getById(note1.getId()).getStatus()).isEqualTo(WmsConstants.OUT_PICKING);
        assertThat(jdbc.queryForObject("SELECT picked_qty FROM wms_outbound_line WHERE note_id=?",
                BigDecimal.class, note1.getId())).isEqualByComparingTo("4");
        assertThat(inventoryService.get(WH, LOC_A, ITEM_1).getQty()).isEqualByComparingTo("96");
        assertThat(inventoryService.get(WH, LOC_A, ITEM_1).getLockedQty()).isEqualByComparingTo("6");

        // 拣完 note1 剩余 6 与 note2 的 6
        pickWaveService.pickTask(wave.getId(), task1, pickReq("6"));
        PickWaveDtos.PickWaveVO completed = pickWaveService.pickTask(wave.getId(), task2, pickReq("6"));
        assertThat(completed.getStatus()).isEqualTo(WmsConstants.WAVE_COMPLETED);
        assertThat(completed.getCompletedAt()).isNotNull();
        assertThat(completed.getTasks()).allMatch(t -> WmsConstants.TASK_PICKED.equals(t.getStatus()));
        assertThat(outboundService.getById(note1.getId()).getStatus()).isEqualTo(WmsConstants.OUT_REVIEW);
        assertThat(outboundService.getById(note2.getId()).getStatus()).isEqualTo(WmsConstants.OUT_REVIEW);
        assertThat(inventoryService.get(WH, LOC_A, ITEM_1).getQty()).isEqualByComparingTo("90");
        assertThat(inventoryService.get(WH, LOC_A, ITEM_1).getLockedQty()).isEqualByComparingTo("0");
        assertThat(inventoryService.get(WH, LOC_B, ITEM_2).getQty()).isEqualByComparingTo("94");

        awaitOutboxSettled(1);
        assertThat(outboxCount("wms.wave.completed", "DONE")).isEqualTo(1);
        assertThat(outboxCount("wms.wave.completed", "DEAD_LETTER")).isZero();
        String payload = jdbc.queryForObject(
                "SELECT payload FROM t_event_outbox WHERE id>? AND event_type='wms.wave.completed' "
                        + "ORDER BY id DESC LIMIT 1", String.class, baselineOutboxId);
        JsonNode json = om.readTree(payload);
        assertThat(json.get("taskCount").asInt()).isEqualTo(2);
        assertThat(json.get("warehouseId").asLong()).isEqualTo(WH);

        // 取消 PENDING 波次后可对同一出库单重建
        WmsOutboundNote note3 = pickingNote("OUT-IT-W3-" + SUFFIX, ITEM_1, "5", LOC_A);
        PickWaveDtos.CreateWaveRequest wreq2 = new PickWaveDtos.CreateWaveRequest();
        wreq2.setWarehouseId(WH);
        wreq2.setNoteIds(List.of(note3.getId()));
        PickWaveDtos.PickWaveVO wave2 = pickWaveService.create(wreq2);
        assertThat(wave2.getStatus()).isEqualTo(WmsConstants.WAVE_PENDING);
        PickWaveDtos.PickWaveVO cancelled = pickWaveService.cancel(wave2.getId());
        assertThat(cancelled.getStatus()).isEqualTo(WmsConstants.WAVE_CANCELLED);
        assertThat(cancelled.getTasks()).allMatch(t -> WmsConstants.TASK_CANCELLED.equals(t.getStatus()));

        PickWaveDtos.PickWaveVO wave3 = pickWaveService.create(wreq2);
        assertThat(wave3.getStatus()).isEqualTo(WmsConstants.WAVE_PENDING);
        assertThat(wave3.getTaskCount()).isEqualTo(1);
        pickWaveService.cancel(wave3.getId());
    }

    // ---------------------------------------------------------------- helpers

    private void seedMasterData() {
        jdbc.update("INSERT INTO wms_warehouse (id, tenant_id, code, name, type, status) VALUES (?,?,?,?,?,?)",
                WH, TENANT, "WH-WMSOP-IT", "WMS Op IT Warehouse", "SELF", "ACTIVE");
        jdbc.update("INSERT INTO wms_location (id, tenant_id, warehouse_id, code, status) VALUES (?,?,?,?,?)",
                LOC_A, TENANT, WH, "LOC-A", "ACTIVE");
        jdbc.update("INSERT INTO wms_location (id, tenant_id, warehouse_id, code, status) VALUES (?,?,?,?,?)",
                LOC_B, TENANT, WH, "LOC-B", "ACTIVE");
        jdbc.update("INSERT INTO wms_location (id, tenant_id, warehouse_id, code, status) VALUES (?,?,?,?,?)",
                LOC_C, TENANT, WH, "LOC-C", "ACTIVE");
        jdbc.update("INSERT INTO wms_item (id, tenant_id, sku, name, uom) VALUES (?,?,?,?,?)",
                ITEM_1, TENANT, "SKU-WMSOP-1", "IT Item 1", "PCS");
        jdbc.update("INSERT INTO wms_item (id, tenant_id, sku, name, uom) VALUES (?,?,?,?,?)",
                ITEM_2, TENANT, "SKU-WMSOP-2", "IT Item 2", "PCS");
    }

    private void resetOutThreshold() {
        jdbc.update("UPDATE wms_threshold_config SET out_amount_threshold=0, out_qty_threshold=0, "
                + "approval_required_when_exceed=1 WHERE tenant_id=?", TENANT);
    }

    private MoveDtos.MoveOrderVO seedMove(String qty) {
        return moveService.create(moveReq(qty));
    }

    private MoveDtos.CreateMoveRequest moveReq(String qty) {
        MoveDtos.MoveLineInput line = new MoveDtos.MoveLineInput();
        line.setItemId(ITEM_1);
        line.setFromLocationId(LOC_A);
        line.setToLocationId(LOC_B);
        line.setQty(new BigDecimal(qty));
        MoveDtos.CreateMoveRequest req = new MoveDtos.CreateMoveRequest();
        req.setWarehouseId(WH);
        req.setReason("库位整理");
        req.setRemark("flow-it");
        req.setLines(List.of(line));
        return req;
    }

    private StockCountDtos.UpdateCountLineRequest updateReq(String actual) {
        StockCountDtos.UpdateCountLineRequest req = new StockCountDtos.UpdateCountLineRequest();
        req.setActualQty(new BigDecimal(actual));
        return req;
    }

    private StockCountDtos.StockCountLineVO findLine(List<StockCountDtos.StockCountLineVO> lines,
                                                     Long locationId, Long itemId) {
        List<StockCountDtos.StockCountLineVO> matched = new ArrayList<>();
        for (StockCountDtos.StockCountLineVO l : lines) {
            if (locationId.equals(l.getLocationId()) && itemId.equals(l.getItemId())) {
                matched.add(l);
            }
        }
        assertThat(matched).as("盘点行 loc=%s item=%s 应唯一存在", locationId, itemId).hasSize(1);
        return matched.get(0);
    }

    private WmsOutboundNote pickingNote(String no, Long itemId, String qty, Long locationId) {
        CreateOutboundNoteRequest req = new CreateOutboundNoteRequest();
        req.setNo(no);
        req.setCustomerId(999L);
        req.setWarehouseId(WH);
        OutboundLineDto line = new OutboundLineDto();
        line.setItemId(itemId);
        line.setQty(new BigDecimal(qty));
        line.setSourceLocationId(locationId);
        req.setLines(List.of(line));
        WmsOutboundNote note = outboundService.create(req);
        outboundService.submit(note.getId());
        assertThat(outboundService.getById(note.getId()).getStatus()).isEqualTo(WmsConstants.OUT_PICKING);
        return note;
    }

    private PickWaveDtos.PickTaskRequest pickReq(String qty) {
        PickWaveDtos.PickTaskRequest req = new PickWaveDtos.PickTaskRequest();
        req.setQty(new BigDecimal(qty));
        return req;
    }

    private long outboxCount(String eventType, String status) {
        return count("SELECT COUNT(*) FROM t_event_outbox WHERE id>? AND event_type=? AND status=?",
                baselineOutboxId, eventType, status);
    }

    private void awaitOutboxSettled(int minEvents) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
        while (System.nanoTime() < deadline) {
            long total = count("SELECT COUNT(*) FROM t_event_outbox WHERE id>?", baselineOutboxId);
            long pending = count("SELECT COUNT(*) FROM t_event_outbox WHERE id>? "
                    + "AND status IN ('PENDING','PROCESSING')", baselineOutboxId);
            if (total >= minEvents && pending == 0) {
                return;
            }
            sleep();
        }
        throw new AssertionError("45s 内 outbox 未派发完成 (minEvents=" + minEvents + ")");
    }

    private static void sleep() {
        try {
            Thread.sleep(200);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private long count(String sql, Object... args) {
        Long n = jdbc.queryForObject(sql, Long.class, args);
        return n == null ? 0L : n;
    }

    private void cleanup() {
        jdbc.update("DELETE FROM wms_pick_task WHERE wave_id IN "
                + "(SELECT id FROM wms_pick_wave WHERE warehouse_id=?)", WH);
        jdbc.update("DELETE FROM wms_pick_wave WHERE warehouse_id=?", WH);
        jdbc.update("DELETE FROM wms_move_line WHERE move_id IN "
                + "(SELECT id FROM wms_move_order WHERE warehouse_id=?)", WH);
        jdbc.update("DELETE FROM wms_move_order WHERE warehouse_id=?", WH);
        jdbc.update("DELETE FROM wms_stock_count_line WHERE count_id IN "
                + "(SELECT id FROM wms_stock_count WHERE warehouse_id=?)", WH);
        jdbc.update("DELETE FROM wms_stock_count WHERE warehouse_id=?", WH);
        jdbc.update("DELETE FROM wms_outbound_line WHERE note_id IN "
                + "(SELECT id FROM wms_outbound_note WHERE warehouse_id=?)", WH);
        jdbc.update("DELETE FROM wms_outbound_note WHERE warehouse_id=?", WH);
        jdbc.update("DELETE FROM wms_inventory WHERE warehouse_id=?", WH);
        jdbc.update("DELETE FROM wms_location WHERE warehouse_id=?", WH);
        jdbc.update("DELETE FROM wms_item WHERE id IN (?,?)", ITEM_1, ITEM_2);
        jdbc.update("DELETE FROM wms_warehouse WHERE id=?", WH);
    }
}
