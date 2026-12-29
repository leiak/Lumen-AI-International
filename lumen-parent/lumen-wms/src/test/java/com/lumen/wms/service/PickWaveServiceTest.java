package com.lumen.wms.service;

import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.EventBus;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.wms.WmsConstants;
import com.lumen.wms.dto.PickWaveDtos;
import com.lumen.wms.entity.WmsOutboundLine;
import com.lumen.wms.entity.WmsOutboundNote;
import com.lumen.wms.entity.WmsPickTask;
import com.lumen.wms.entity.WmsPickWave;
import com.lumen.wms.entity.WmsWarehouse;
import com.lumen.wms.error.WmsErrorCode;
import com.lumen.wms.event.WmsOperationEvent;
import com.lumen.wms.exception.IllegalNoteStateException;
import com.lumen.wms.exception.WarehouseNotFoundException;
import com.lumen.wms.exception.WmsException;
import com.lumen.wms.mapper.WmsPickWaveMapper;
import com.lumen.wms.mapper.WmsWarehouseMapper;
import com.lumen.wms.service.impl.PickWaveServiceImpl;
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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 4.54 波次拣货服务单测（纯 Mockito）. */
@ExtendWith(MockitoExtension.class)
@DisplayName("PickWaveService 波次拣货单测")
class PickWaveServiceTest {

    @Mock private WmsPickWaveMapper mapper;
    @Mock private WmsWarehouseMapper warehouseMapper;
    @Mock private OutboundService outboundService;
    @Mock private NumberGenerator numberGenerator;
    @Mock private EventBus eventBus;

    @InjectMocks private PickWaveServiceImpl service;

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

    private static WmsOutboundNote note(Long id, Long warehouseId, String status) {
        WmsOutboundNote n = new WmsOutboundNote();
        n.setId(id);
        n.setTenantId(1L);
        n.setWarehouseId(warehouseId);
        n.setStatus(status);
        return n;
    }

    private static WmsOutboundLine outLine(Long id, Long noteId, int lineNo, Long itemId,
                                           String qty, String pickedQty, Long locationId) {
        WmsOutboundLine l = new WmsOutboundLine();
        l.setId(id);
        l.setTenantId(1L);
        l.setNoteId(noteId);
        l.setLineNo(lineNo);
        l.setItemId(itemId);
        l.setQty(new BigDecimal(qty));
        l.setPickedQty(new BigDecimal(pickedQty));
        l.setSourceLocationId(locationId);
        return l;
    }

    private static WmsPickWave wave(Long id, Long warehouseId, String status) {
        WmsPickWave w = new WmsPickWave();
        w.setId(id);
        w.setTenantId(1L);
        w.setWaveNo("WV20261229-0001");
        w.setWarehouseId(warehouseId);
        w.setStatus(status);
        w.setTaskCount(1);
        return w;
    }

    private static WmsPickTask task(Long id, Long waveId, Long noteId, Long lineId, Long locId,
                                    Long itemId, String qty, String pickedQty, String status, int seq) {
        WmsPickTask t = new WmsPickTask();
        t.setId(id);
        t.setTenantId(1L);
        t.setWaveId(waveId);
        t.setOutboundNoteId(noteId);
        t.setOutboundLineId(lineId);
        t.setWarehouseId(10L);
        t.setLocationId(locId);
        t.setItemId(itemId);
        t.setQty(new BigDecimal(qty));
        t.setPickedQty(new BigDecimal(pickedQty));
        t.setStatus(status);
        t.setSeqNo(seq);
        return t;
    }

    private static PickWaveDtos.CreateWaveRequest req(Long warehouseId, List<Long> noteIds) {
        PickWaveDtos.CreateWaveRequest r = new PickWaveDtos.CreateWaveRequest();
        r.setWarehouseId(warehouseId);
        r.setNoteIds(noteIds);
        r.setRemark("早班波次");
        return r;
    }

    private static PickWaveDtos.PickTaskRequest pickReq(String qty) {
        PickWaveDtos.PickTaskRequest r = new PickWaveDtos.PickTaskRequest();
        r.setQty(new BigDecimal(qty));
        return r;
    }

    private void stubWaveInsert() {
        doAnswer(inv -> {
            WmsPickWave w = inv.getArgument(0);
            w.setId(800L);
            return 1;
        }).when(mapper).insert(any(WmsPickWave.class));
    }

    private void assertCode(Runnable action, WmsErrorCode expected) {
        assertThatThrownBy(action::run)
                .isInstanceOf(WmsException.class)
                .satisfies(e -> assertThat(((WmsException) e).getErrorCode()).isEqualTo(expected));
    }

    // ---------------------------------------------------------------- create

    @Test
    @DisplayName("创建：按出库行剩余量生成任务（跳过已拣完行），部分已拣只生成剩余量")
    void createGeneratesTasksFromRemainingQty() {
        when(warehouseMapper.selectById(10L)).thenReturn(warehouse());
        when(outboundService.getById(1001L)).thenReturn(note(1001L, 10L, WmsConstants.OUT_PICKING));
        when(outboundService.getById(1002L)).thenReturn(note(1002L, 10L, WmsConstants.OUT_PICKING));
        when(mapper.countActiveWaveTaskByNote(1001L)).thenReturn(0);
        when(mapper.countActiveWaveTaskByNote(1002L)).thenReturn(0);
        when(outboundService.listLines(1001L)).thenReturn(List.of(
                outLine(2001L, 1001L, 1, 501L, "10", "0", 101L),
                outLine(2002L, 1001L, 2, 502L, "8", "3", 102L),
                outLine(2003L, 1001L, 3, 503L, "4", "4", 103L)));
        when(outboundService.listLines(1002L)).thenReturn(List.of(
                outLine(2004L, 1002L, 1, 504L, "6", "0", 104L)));
        when(numberGenerator.generate(WmsConstants.NO_WAVE)).thenReturn("WV20261229-0001");
        stubWaveInsert();

        PickWaveDtos.PickWaveVO vo = service.create(req(10L, List.of(1001L, 1002L)));

        assertThat(vo.getId()).isEqualTo(800L);
        assertThat(vo.getWaveNo()).isEqualTo("WV20261229-0001");
        assertThat(vo.getStatus()).isEqualTo(WmsConstants.WAVE_PENDING);
        assertThat(vo.getTaskCount()).isEqualTo(3);
        assertThat(vo.getTasks()).hasSize(3);

        ArgumentCaptor<WmsPickTask> cap = ArgumentCaptor.forClass(WmsPickTask.class);
        verify(mapper, times(3)).insertTask(cap.capture());
        List<WmsPickTask> tasks = cap.getAllValues();
        assertThat(tasks).extracting(WmsPickTask::getSeqNo).containsExactly(1, 2, 3);
        assertThat(tasks).extracting(WmsPickTask::getOutboundLineId)
                .containsExactly(2001L, 2002L, 2004L);
        assertThat(tasks).extracting(WmsPickTask::getQty)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("10"), new BigDecimal("5"), new BigDecimal("6"));
        assertThat(tasks).extracting(WmsPickTask::getLocationId).containsExactly(101L, 102L, 104L);
        assertThat(tasks).allMatch(t -> t.getWaveId().equals(800L)
                && t.getTenantId().equals(1L)
                && t.getStatus().equals(WmsConstants.TASK_PENDING)
                && t.getPickedQty().signum() == 0
                && t.getPickedAt() == null);
    }

    @Test
    @DisplayName("创建拒绝：非 PICKING / 跨仓 / 已在活动波次 / 无剩余行 → WAVE_NOTE_INVALID；空 noteIds / 缺仓库")
    void createRejectsInvalidNotes() {
        when(warehouseMapper.selectById(10L)).thenReturn(warehouse());

        // 非 PICKING
        when(outboundService.getById(1001L)).thenReturn(note(1001L, 10L, WmsConstants.OUT_DRAFT));
        assertCode(() -> service.create(req(10L, List.of(1001L))), WmsErrorCode.WAVE_NOTE_INVALID);

        // 跨仓
        lenient().when(outboundService.getById(1002L)).thenReturn(note(1002L, 99L, WmsConstants.OUT_PICKING));
        assertCode(() -> service.create(req(10L, List.of(1002L))), WmsErrorCode.WAVE_NOTE_INVALID);

        // 已在活动波次
        lenient().when(outboundService.getById(1003L)).thenReturn(note(1003L, 10L, WmsConstants.OUT_PICKING));
        lenient().when(mapper.countActiveWaveTaskByNote(1003L)).thenReturn(1);
        assertCode(() -> service.create(req(10L, List.of(1003L))), WmsErrorCode.WAVE_NOTE_INVALID);

        // 无剩余行（全部已拣完）
        lenient().when(outboundService.getById(1004L)).thenReturn(note(1004L, 10L, WmsConstants.OUT_PICKING));
        lenient().when(mapper.countActiveWaveTaskByNote(1004L)).thenReturn(0);
        lenient().when(outboundService.listLines(1004L)).thenReturn(List.of(
                outLine(2044L, 1004L, 1, 501L, "5", "5", 101L)));
        assertCode(() -> service.create(req(10L, List.of(1004L))), WmsErrorCode.WAVE_NOTE_INVALID);

        // 空 noteIds
        assertThatThrownBy(() -> service.create(req(10L, List.of())))
                .isInstanceOf(IllegalNoteStateException.class);

        // 仓库不存在
        when(warehouseMapper.selectById(11L)).thenReturn(null);
        assertThatThrownBy(() -> service.create(req(11L, List.of(1001L))))
                .isInstanceOf(WarehouseNotFoundException.class);

        verify(mapper, never()).insert(any(WmsPickWave.class));
        verify(mapper, never()).insertTask(any());
    }

    // --------------------------------------------------------------- pickTask

    @Test
    @DisplayName("拣货：部分拣 → 任务 PICKING、累加 pickedQty；波次首次拣货 PENDING→PICKING")
    void pickTaskPartialAccumulates() {
        WmsPickWave w = wave(800L, 10L, WmsConstants.WAVE_PENDING);
        WmsPickTask t1 = task(3001L, 800L, 1001L, 2001L, 101L, 501L, "10", "0", WmsConstants.TASK_PENDING, 1);
        WmsPickTask t2 = task(3002L, 800L, 1001L, 2002L, 102L, 502L, "6", "0", WmsConstants.TASK_PENDING, 2);
        when(mapper.selectById(800L)).thenReturn(w);
        when(mapper.selectTaskById(3001L)).thenReturn(t1);
        when(mapper.selectTasksByWaveId(800L)).thenReturn(List.of(t1, t2));

        PickWaveDtos.PickWaveVO vo = service.pickTask(800L, 3001L, pickReq("4"));

        verify(outboundService).pickLine(1001L, 2001L, new BigDecimal("4"));
        assertThat(t1.getPickedQty()).isEqualByComparingTo("4");
        assertThat(t1.getStatus()).isEqualTo(WmsConstants.TASK_PICKING);
        assertThat(t1.getPickedAt()).isNull();
        assertThat(w.getStatus()).isEqualTo(WmsConstants.WAVE_PICKING);
        assertThat(w.getStartedAt()).isNotNull();
        verify(mapper).updateTaskById(t1);
        verify(mapper).updateById(w);
        verifyNoInteractions(eventBus);
        assertThat(vo.getStatus()).isEqualTo(WmsConstants.WAVE_PICKING);
    }

    @Test
    @DisplayName("拣货：拣完任务 → PICKED；全部任务拣完 → 波次 COMPLETED 并发布 wms.wave.completed")
    void pickTaskCompletesWaveWhenAllPicked() {
        WmsPickWave w = wave(800L, 10L, WmsConstants.WAVE_PICKING);
        WmsPickTask t1 = task(3001L, 800L, 1001L, 2001L, 101L, 501L, "10", "10", WmsConstants.TASK_PICKED, 1);
        WmsPickTask t2 = task(3002L, 800L, 1001L, 2002L, 102L, 502L, "6", "2", WmsConstants.TASK_PICKING, 2);
        when(mapper.selectById(800L)).thenReturn(w);
        when(mapper.selectTaskById(3002L)).thenReturn(t2);
        when(mapper.selectTasksByWaveId(800L)).thenReturn(List.of(t1, t2));

        PickWaveDtos.PickWaveVO vo = service.pickTask(800L, 3002L, pickReq("4"));

        verify(outboundService).pickLine(1001L, 2002L, new BigDecimal("4"));
        assertThat(t2.getPickedQty()).isEqualByComparingTo("6");
        assertThat(t2.getStatus()).isEqualTo(WmsConstants.TASK_PICKED);
        assertThat(t2.getPickedAt()).isNotNull();
        assertThat(w.getStatus()).isEqualTo(WmsConstants.WAVE_COMPLETED);
        assertThat(w.getCompletedAt()).isNotNull();
        assertThat(vo.getStatus()).isEqualTo(WmsConstants.WAVE_COMPLETED);
        verify(mapper).updateTaskById(t2);
        verify(mapper).updateById(w);

        ArgumentCaptor<DomainEvent> evtCap = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus).publish(evtCap.capture());
        assertThat(evtCap.getValue()).isInstanceOf(WmsOperationEvent.WaveCompleted.class);
        WmsOperationEvent.WaveCompleted evt = (WmsOperationEvent.WaveCompleted) evtCap.getValue();
        assertThat(evt.eventType()).isEqualTo(WmsOperationEvent.WAVE_COMPLETED);
        assertThat(evt.tenantId()).isEqualTo(1L);
        assertThat(evt.aggregateId()).isEqualTo("800");
        assertThat(evt.getWarehouseId()).isEqualTo(10L);
        assertThat(evt.getTaskCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("拣货拒绝：任务不属于该波次 → WAVE_TASK_NOT_FOUND；超拣/qty≤0/状态非法 → 50015")
    void pickTaskRejections() {
        WmsPickWave w = wave(800L, 10L, WmsConstants.WAVE_PICKING);
        lenient().when(mapper.selectById(800L)).thenReturn(w);

        // 任务不属于该波次
        WmsPickTask foreign = task(3009L, 999L, 1001L, 2001L, 101L, 501L, "10", "0", WmsConstants.TASK_PENDING, 1);
        lenient().when(mapper.selectTaskById(3009L)).thenReturn(foreign);
        assertCode(() -> service.pickTask(800L, 3009L, pickReq("1")), WmsErrorCode.WAVE_TASK_NOT_FOUND);

        // 任务不存在
        lenient().when(mapper.selectTaskById(3010L)).thenReturn(null);
        assertCode(() -> service.pickTask(800L, 3010L, pickReq("1")), WmsErrorCode.WAVE_TASK_NOT_FOUND);

        // 超拣
        WmsPickTask t1 = task(3001L, 800L, 1001L, 2001L, 101L, 501L, "10", "8", WmsConstants.TASK_PICKING, 1);
        lenient().when(mapper.selectTaskById(3001L)).thenReturn(t1);
        assertThatThrownBy(() -> service.pickTask(800L, 3001L, pickReq("5")))
                .isInstanceOf(IllegalNoteStateException.class);
        // qty ≤ 0
        assertThatThrownBy(() -> service.pickTask(800L, 3001L, pickReq("0")))
                .isInstanceOf(IllegalNoteStateException.class);

        // 任务已 PICKED
        WmsPickTask picked = task(3002L, 800L, 1001L, 2002L, 101L, 501L, "5", "5", WmsConstants.TASK_PICKED, 2);
        lenient().when(mapper.selectTaskById(3002L)).thenReturn(picked);
        assertThatThrownBy(() -> service.pickTask(800L, 3002L, pickReq("1")))
                .isInstanceOf(IllegalNoteStateException.class);

        // 波次已 COMPLETED / CANCELLED
        lenient().when(mapper.selectById(801L)).thenReturn(wave(801L, 10L, WmsConstants.WAVE_COMPLETED));
        assertThatThrownBy(() -> service.pickTask(801L, 3001L, pickReq("1")))
                .isInstanceOf(IllegalNoteStateException.class);
        lenient().when(mapper.selectById(802L)).thenReturn(wave(802L, 10L, WmsConstants.WAVE_CANCELLED));
        assertThatThrownBy(() -> service.pickTask(802L, 3001L, pickReq("1")))
                .isInstanceOf(IllegalNoteStateException.class);

        verify(outboundService, never()).pickLine(anyLong(), anyLong(), any());
        verify(mapper, never()).updateTaskById(any());
        verifyNoInteractions(eventBus);
    }

    // ----------------------------------------------------------------- cancel

    @Test
    @DisplayName("取消：仅 PENDING → 任务全置 CANCELLED、波次 CANCELLED；PICKING 拒绝")
    void cancelOnlyPending() {
        WmsPickWave w = wave(800L, 10L, WmsConstants.WAVE_PENDING);
        when(mapper.selectById(800L)).thenReturn(w);
        when(mapper.selectTasksByWaveId(800L)).thenReturn(List.of(
                task(3001L, 800L, 1001L, 2001L, 101L, 501L, "10", "0", WmsConstants.TASK_CANCELLED, 1)));

        PickWaveDtos.PickWaveVO vo = service.cancel(800L);

        verify(mapper).updateTasksStatusByWaveId(800L, WmsConstants.TASK_CANCELLED);
        assertThat(w.getStatus()).isEqualTo(WmsConstants.WAVE_CANCELLED);
        assertThat(w.getCancelledAt()).isNotNull();
        assertThat(vo.getStatus()).isEqualTo(WmsConstants.WAVE_CANCELLED);
        verify(mapper).updateById(w);

        lenient().when(mapper.selectById(801L)).thenReturn(wave(801L, 10L, WmsConstants.WAVE_PICKING));
        assertThatThrownBy(() -> service.cancel(801L)).isInstanceOf(IllegalNoteStateException.class);
        verify(mapper, never()).updateTasksStatusByWaveId(eq(801L), any());
        verifyNoInteractions(outboundService, eventBus);
    }

    @Test
    @DisplayName("取消后同出库单可再次创建波次（活动判定只认 PENDING/PICKING）")
    void recreateAfterCancel() {
        // 取消一张 PENDING 波次
        WmsPickWave old = wave(800L, 10L, WmsConstants.WAVE_PENDING);
        when(mapper.selectById(800L)).thenReturn(old);
        when(mapper.selectTasksByWaveId(800L)).thenReturn(List.of());
        service.cancel(800L);
        assertThat(old.getStatus()).isEqualTo(WmsConstants.WAVE_CANCELLED);

        // 再次创建：countActiveWaveTaskByNote 返回 0（已取消波次不算活动）
        when(warehouseMapper.selectById(10L)).thenReturn(warehouse());
        when(outboundService.getById(1001L)).thenReturn(note(1001L, 10L, WmsConstants.OUT_PICKING));
        when(mapper.countActiveWaveTaskByNote(1001L)).thenReturn(0);
        when(outboundService.listLines(1001L)).thenReturn(List.of(
                outLine(2001L, 1001L, 1, 501L, "10", "0", 101L)));
        when(numberGenerator.generate(WmsConstants.NO_WAVE)).thenReturn("WV20261229-0002");
        stubWaveInsert();

        PickWaveDtos.PickWaveVO vo = service.create(req(10L, List.of(1001L)));
        assertThat(vo.getStatus()).isEqualTo(WmsConstants.WAVE_PENDING);
        assertThat(vo.getTaskCount()).isEqualTo(1);
        verify(mapper).countActiveWaveTaskByNote(1001L);
    }
}
