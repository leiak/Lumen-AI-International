package com.lumen.wms.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lumen.common.api.PageResult;
import com.lumen.common.tenant.TenantContext;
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
import com.lumen.wms.service.OutboundService;
import com.lumen.wms.service.PickWaveService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 拣货波次服务实现（4.54）.
 *
 * <p>口径：任务按出库单行（非 SKU 聚合）生成，{@code qty = 剩余未拣量}；
 * 拣货内部委托 {@link OutboundService#pickLine}，复用既有扣库存/释放锁定/翻 REVIEW 语义；
 * 首次拣货波次 PENDING→PICKING，全部任务 PICKED 时 COMPLETED 并发布 wms.wave.completed.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PickWaveServiceImpl implements PickWaveService {

    private final WmsPickWaveMapper mapper;
    private final WmsWarehouseMapper warehouseMapper;
    private final OutboundService outboundService;
    private final NumberGenerator numberGenerator;
    private final EventBus eventBus;

    @Override
    public PageResult<PickWaveDtos.PickWaveVO> page(long pageNum, long pageSize, String keyword,
                                                    Long warehouseId, String status) {
        Page<WmsPickWave> p = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<WmsPickWave> qw = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            qw.like(WmsPickWave::getWaveNo, keyword);
        }
        if (warehouseId != null) {
            qw.eq(WmsPickWave::getWarehouseId, warehouseId);
        }
        if (status != null && !status.isBlank()) {
            qw.eq(WmsPickWave::getStatus, status);
        }
        qw.orderByDesc(WmsPickWave::getId);
        Page<WmsPickWave> res = mapper.selectPage(p, qw);
        List<PickWaveDtos.PickWaveVO> vos = res.getRecords().stream()
                .map(w -> toVO(w, null))
                .toList();
        return PageResult.of(vos, res.getTotal(), pageNum, pageSize);
    }

    @Override
    public PickWaveDtos.PickWaveVO getById(Long id) {
        return toVO(requireWave(id), null);
    }

    @Override
    public PickWaveDtos.PickWaveVO getDetail(Long id) {
        WmsPickWave wave = requireWave(id);
        return toVO(wave, mapper.selectTasksByWaveId(id));
    }

    @Override
    @Transactional
    public PickWaveDtos.PickWaveVO create(PickWaveDtos.CreateWaveRequest req) {
        if (req == null || req.getNoteIds() == null || req.getNoteIds().isEmpty()) {
            throw new IllegalNoteStateException("波次至少需要 1 张出库单");
        }
        Long warehouseId = req.getWarehouseId();
        if (warehouseId == null) {
            throw new WarehouseNotFoundException((Long) null);
        }
        WmsWarehouse wh = warehouseMapper.selectById(warehouseId);
        if (wh == null) {
            throw new WarehouseNotFoundException(warehouseId);
        }
        Long tenantId = TenantContext.require();
        Set<Long> noteIds = new LinkedHashSet<>(req.getNoteIds());
        List<WmsPickTask> tasks = new ArrayList<>();
        int seq = 1;
        for (Long noteId : noteIds) {
            if (noteId == null) {
                throw new WmsException(WmsErrorCode.WAVE_NOTE_INVALID, "出库单 ID 不能为空");
            }
            WmsOutboundNote note = outboundService.getById(noteId);
            if (!warehouseId.equals(note.getWarehouseId())
                    || !WmsConstants.OUT_PICKING.equals(note.getStatus())) {
                throw new WmsException(WmsErrorCode.WAVE_NOTE_INVALID,
                        "出库单不可加入波次: noteId=" + noteId
                                + " warehouseId=" + note.getWarehouseId()
                                + " status=" + note.getStatus());
            }
            if (mapper.countActiveWaveTaskByNote(noteId) > 0) {
                throw new WmsException(WmsErrorCode.WAVE_NOTE_INVALID,
                        "出库单已在活动波次中: noteId=" + noteId);
            }
            List<WmsOutboundLine> lines = outboundService.listLines(noteId);
            int created = 0;
            if (lines != null) {
                for (WmsOutboundLine line : lines) {
                    BigDecimal picked = line.getPickedQty() == null ? BigDecimal.ZERO : line.getPickedQty();
                    BigDecimal remaining = line.getQty().subtract(picked);
                    if (remaining.signum() <= 0) {
                        continue;
                    }
                    WmsPickTask task = new WmsPickTask();
                    task.setTenantId(tenantId);
                    task.setOutboundNoteId(noteId);
                    task.setOutboundLineId(line.getId());
                    task.setWarehouseId(warehouseId);
                    task.setLocationId(line.getSourceLocationId());
                    task.setItemId(line.getItemId());
                    task.setQty(remaining);
                    task.setPickedQty(BigDecimal.ZERO);
                    task.setStatus(WmsConstants.TASK_PENDING);
                    task.setSeqNo(seq++);
                    tasks.add(task);
                    created++;
                }
            }
            if (created == 0) {
                throw new WmsException(WmsErrorCode.WAVE_NOTE_INVALID,
                        "出库单无可拣剩余行: noteId=" + noteId);
            }
        }

        WmsPickWave wave = new WmsPickWave();
        wave.setTenantId(tenantId);
        wave.setWaveNo(numberGenerator.generate(WmsConstants.NO_WAVE));
        wave.setWarehouseId(warehouseId);
        wave.setStatus(WmsConstants.WAVE_PENDING);
        wave.setTaskCount(tasks.size());
        wave.setRemark(req.getRemark());
        mapper.insert(wave);
        for (WmsPickTask task : tasks) {
            task.setWaveId(wave.getId());
            mapper.insertTask(task);
        }
        log.info("[wms.wave] created: id={} waveNo={} warehouse={} tasks={}",
                wave.getId(), wave.getWaveNo(), warehouseId, tasks.size());
        return toVO(wave, tasks);
    }

    @Override
    @Transactional
    public PickWaveDtos.PickWaveVO pickTask(Long waveId, Long taskId, PickWaveDtos.PickTaskRequest req) {
        WmsPickWave wave = requireWave(waveId);
        if (!WmsConstants.WAVE_PENDING.equals(wave.getStatus())
                && !WmsConstants.WAVE_PICKING.equals(wave.getStatus())) {
            throw new IllegalNoteStateException(
                    "波次不可拣货: id=" + waveId + " status=" + wave.getStatus());
        }
        WmsPickTask task = taskId == null ? null : mapper.selectTaskById(taskId);
        if (task == null || !waveId.equals(task.getWaveId())) {
            throw new WmsException(WmsErrorCode.WAVE_TASK_NOT_FOUND,
                    "拣货任务未找到: waveId=" + waveId + " taskId=" + taskId);
        }
        if (!WmsConstants.TASK_PENDING.equals(task.getStatus())
                && !WmsConstants.TASK_PICKING.equals(task.getStatus())) {
            throw new IllegalNoteStateException(
                    "任务不可拣货: taskId=" + taskId + " status=" + task.getStatus());
        }
        BigDecimal qty = req == null ? null : req.getQty();
        if (qty == null || qty.signum() <= 0) {
            throw new IllegalNoteStateException("拣货数量必须 > 0: taskId=" + taskId);
        }
        BigDecimal current = task.getPickedQty() == null ? BigDecimal.ZERO : task.getPickedQty();
        BigDecimal next = current.add(qty);
        if (next.compareTo(task.getQty()) > 0) {
            throw new IllegalNoteStateException(
                    "拣货数量超过任务应拣量: taskId=" + taskId
                            + " qty=" + task.getQty() + " picked=" + next);
        }

        outboundService.pickLine(task.getOutboundNoteId(), task.getOutboundLineId(), qty);

        LocalDateTime now = LocalDateTime.now();
        task.setPickedQty(next);
        if (next.compareTo(task.getQty()) >= 0) {
            task.setStatus(WmsConstants.TASK_PICKED);
            task.setPickedAt(now);
        } else {
            task.setStatus(WmsConstants.TASK_PICKING);
        }
        mapper.updateTaskById(task);

        if (WmsConstants.WAVE_PENDING.equals(wave.getStatus())) {
            wave.setStatus(WmsConstants.WAVE_PICKING);
            wave.setStartedAt(now);
        }

        List<WmsPickTask> tasks = mapper.selectTasksByWaveId(waveId);
        boolean allPicked = tasks != null && !tasks.isEmpty()
                && tasks.stream().allMatch(t -> WmsConstants.TASK_PICKED.equals(t.getStatus()));
        boolean justCompleted = false;
        if (allPicked) {
            wave.setStatus(WmsConstants.WAVE_COMPLETED);
            wave.setCompletedAt(now);
            justCompleted = true;
        }
        mapper.updateById(wave);
        if (justCompleted) {
            eventBus.publish(WmsOperationEvent.waveCompleted(
                    resolveTenant(wave), wave.getId(), wave.getWarehouseId(), tasks.size()));
            log.info("[wms.wave] completed: id={} tasks={}", waveId, tasks.size());
        }
        return toVO(wave, tasks);
    }

    @Override
    @Transactional
    public PickWaveDtos.PickWaveVO cancel(Long waveId) {
        WmsPickWave wave = requireWave(waveId);
        if (!WmsConstants.WAVE_PENDING.equals(wave.getStatus())) {
            throw new IllegalNoteStateException(
                    "仅 PENDING 波次可取消: id=" + waveId + " status=" + wave.getStatus());
        }
        mapper.updateTasksStatusByWaveId(waveId, WmsConstants.TASK_CANCELLED);
        wave.setStatus(WmsConstants.WAVE_CANCELLED);
        wave.setCancelledAt(LocalDateTime.now());
        mapper.updateById(wave);
        log.info("[wms.wave] cancelled: id={}", waveId);
        return toVO(wave, mapper.selectTasksByWaveId(waveId));
    }

    // ====================================================================
    // helpers
    // ====================================================================

    private WmsPickWave requireWave(Long id) {
        WmsPickWave wave = id == null ? null : mapper.selectById(id);
        if (wave == null) {
            throw new WmsException(WmsErrorCode.WAVE_NOT_FOUND, "拣货波次未找到: id=" + id);
        }
        return wave;
    }

    private Long resolveTenant(WmsPickWave wave) {
        return wave.getTenantId() != null ? wave.getTenantId() : TenantContext.require();
    }

    private PickWaveDtos.PickWaveVO toVO(WmsPickWave wave, List<WmsPickTask> tasks) {
        if (wave == null) {
            return null;
        }
        PickWaveDtos.PickWaveVO vo = new PickWaveDtos.PickWaveVO();
        BeanUtils.copyProperties(wave, vo, "tasks");
        if (tasks != null) {
            List<PickWaveDtos.PickTaskVO> tvos = new ArrayList<>();
            for (WmsPickTask task : tasks) {
                PickWaveDtos.PickTaskVO tvo = new PickWaveDtos.PickTaskVO();
                BeanUtils.copyProperties(task, tvo);
                tvos.add(tvo);
            }
            vo.setTasks(tvos);
        }
        return vo;
    }
}
