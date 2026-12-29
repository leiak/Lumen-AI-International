package com.lumen.wms.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lumen.common.api.PageResult;
import com.lumen.common.tenant.TenantContext;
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
import com.lumen.wms.exception.ItemNotFoundException;
import com.lumen.wms.exception.WarehouseNotFoundException;
import com.lumen.wms.exception.WmsException;
import com.lumen.wms.mapper.WmsItemMapper;
import com.lumen.wms.mapper.WmsLocationMapper;
import com.lumen.wms.mapper.WmsMoveOrderMapper;
import com.lumen.wms.mapper.WmsWarehouseMapper;
import com.lumen.wms.service.InventoryMoveService;
import com.lumen.wms.service.WmsInventoryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 移库单服务实现（4.54）.
 *
 * <p>口径：仅同仓库位间移库；整单全量原子执行（逐行 source -qty / target +qty，
 * 任一行失败整单事务回滚，状态保持 DRAFT）；行表整量替换走物理删除.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InventoryMoveServiceImpl implements InventoryMoveService {

    private final WmsMoveOrderMapper mapper;
    private final WmsWarehouseMapper warehouseMapper;
    private final WmsLocationMapper locationMapper;
    private final WmsItemMapper itemMapper;
    private final WmsInventoryService inventoryService;
    private final NumberGenerator numberGenerator;
    private final EventBus eventBus;

    @Override
    public PageResult<MoveDtos.MoveOrderVO> page(long pageNum, long pageSize, String keyword,
                                                 Long warehouseId, String status) {
        Page<WmsMoveOrder> p = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<WmsMoveOrder> qw = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            qw.like(WmsMoveOrder::getMoveNo, keyword);
        }
        if (warehouseId != null) {
            qw.eq(WmsMoveOrder::getWarehouseId, warehouseId);
        }
        if (status != null && !status.isBlank()) {
            qw.eq(WmsMoveOrder::getStatus, status);
        }
        qw.orderByDesc(WmsMoveOrder::getId);
        Page<WmsMoveOrder> res = mapper.selectPage(p, qw);
        List<MoveDtos.MoveOrderVO> vos = res.getRecords().stream()
                .map(o -> toVO(o, null))
                .toList();
        return PageResult.of(vos, res.getTotal(), pageNum, pageSize);
    }

    @Override
    public MoveDtos.MoveOrderVO getById(Long id) {
        return toVO(requireOrder(id), null);
    }

    @Override
    public MoveDtos.MoveOrderVO getDetail(Long id) {
        WmsMoveOrder order = requireOrder(id);
        return toVO(order, mapper.selectLinesByMoveId(id));
    }

    @Override
    @Transactional
    public MoveDtos.MoveOrderVO create(MoveDtos.CreateMoveRequest req) {
        if (req == null || req.getLines() == null || req.getLines().isEmpty()) {
            throw new IllegalNoteStateException("移库单至少要有 1 条行");
        }
        Long warehouseId = req.getWarehouseId();
        if (warehouseId == null) {
            throw new WarehouseNotFoundException((Long) null);
        }
        WmsWarehouse wh = warehouseMapper.selectById(warehouseId);
        if (wh == null) {
            throw new WarehouseNotFoundException(warehouseId);
        }
        validateLines(warehouseId, req.getLines());

        Long tenantId = TenantContext.require();
        WmsMoveOrder order = new WmsMoveOrder();
        order.setTenantId(tenantId);
        order.setMoveNo(numberGenerator.generate(WmsConstants.NO_MOVE));
        order.setWarehouseId(warehouseId);
        order.setStatus(WmsConstants.MOVE_DRAFT);
        order.setReason(req.getReason());
        order.setRemark(req.getRemark());
        mapper.insert(order);

        List<WmsMoveLine> lines = insertLines(tenantId, order.getId(), req.getLines());
        return toVO(order, lines);
    }

    @Override
    @Transactional
    public MoveDtos.MoveOrderVO update(Long id, MoveDtos.UpdateMoveRequest req) {
        WmsMoveOrder order = requireOrder(id);
        mustDraft(order, "更新");
        if (req == null) {
            req = new MoveDtos.UpdateMoveRequest();
        }
        if (req.getReason() != null) {
            order.setReason(req.getReason());
        }
        if (req.getRemark() != null) {
            order.setRemark(req.getRemark());
        }
        List<WmsMoveLine> lines;
        if (req.getLines() != null) {
            if (req.getLines().isEmpty()) {
                throw new IllegalNoteStateException("移库单至少要有 1 条行");
            }
            validateLines(order.getWarehouseId(), req.getLines());
            mapper.deleteLinesByMoveId(id);
            lines = insertLines(resolveTenant(order), id, req.getLines());
        } else {
            lines = mapper.selectLinesByMoveId(id);
        }
        mapper.updateById(order);
        return toVO(order, lines);
    }

    @Override
    @Transactional
    public void delete(Long id) {
        WmsMoveOrder order = requireOrder(id);
        mustDraft(order, "删除");
        mapper.deleteById(id);
        mapper.deleteLinesByMoveId(id);
    }

    @Override
    @Transactional
    public MoveDtos.MoveOrderVO execute(Long id) {
        WmsMoveOrder order = requireOrder(id);
        mustDraft(order, "执行");
        List<WmsMoveLine> lines = mapper.selectLinesByMoveId(id);
        if (lines == null || lines.isEmpty()) {
            throw new IllegalNoteStateException("移库单至少要有 1 条行: id=" + id);
        }

        BigDecimal totalQty = BigDecimal.ZERO;
        for (WmsMoveLine line : lines) {
            if (line.getQty() == null || line.getQty().signum() <= 0) {
                throw new IllegalNoteStateException(
                        "移库行 qty 必须 > 0: id=" + id + " line=" + line.getId());
            }
            if (line.getFromLocationId().equals(line.getToLocationId())) {
                throw new WmsException(WmsErrorCode.MOVE_LOCATION_INVALID,
                        "源库位与目标库位不能相同: locationId=" + line.getFromLocationId());
            }
            requireActiveLocation(order.getWarehouseId(), line.getFromLocationId());
            requireActiveLocation(order.getWarehouseId(), line.getToLocationId());
            if (itemMapper.selectById(line.getItemId()) == null) {
                throw new ItemNotFoundException(line.getItemId());
            }
            Long wh = order.getWarehouseId();
            inventoryService.adjustDelta(wh, line.getFromLocationId(), line.getItemId(),
                    line.getQty().negate());
            inventoryService.addQty(wh, line.getToLocationId(), line.getItemId(), line.getQty());
            totalQty = totalQty.add(line.getQty());
        }

        order.setStatus(WmsConstants.MOVE_DONE);
        order.setExecutedAt(LocalDateTime.now());
        mapper.updateById(order);

        eventBus.publish(WmsOperationEvent.moveCompleted(
                resolveTenant(order), order.getId(), order.getWarehouseId(), lines.size(), totalQty));
        log.info("[wms.move] executed: id={} warehouse={} lines={} totalQty={}",
                id, order.getWarehouseId(), lines.size(), totalQty);
        return toVO(order, lines);
    }

    @Override
    @Transactional
    public MoveDtos.MoveOrderVO cancel(Long id) {
        WmsMoveOrder order = requireOrder(id);
        mustDraft(order, "取消");
        order.setStatus(WmsConstants.MOVE_CANCELLED);
        order.setCancelledAt(LocalDateTime.now());
        mapper.updateById(order);
        return toVO(order, mapper.selectLinesByMoveId(id));
    }

    // ====================================================================
    // helpers
    // ====================================================================

    private WmsMoveOrder requireOrder(Long id) {
        WmsMoveOrder order = id == null ? null : mapper.selectById(id);
        if (order == null) {
            throw new WmsException(WmsErrorCode.MOVE_NOT_FOUND, "移库单未找到: id=" + id);
        }
        return order;
    }

    private void mustDraft(WmsMoveOrder order, String action) {
        if (!WmsConstants.MOVE_DRAFT.equals(order.getStatus())) {
            throw new IllegalNoteStateException(
                    "仅 DRAFT 移库单可" + action + ": id=" + order.getId()
                            + " status=" + order.getStatus());
        }
    }

    private void validateLines(Long warehouseId, List<MoveDtos.MoveLineInput> lines) {
        for (MoveDtos.MoveLineInput in : lines) {
            if (in == null || in.getItemId() == null || in.getFromLocationId() == null
                    || in.getToLocationId() == null) {
                throw new IllegalNoteStateException("移库行缺少必填字段");
            }
            if (in.getQty() == null || in.getQty().signum() <= 0) {
                throw new IllegalNoteStateException("移库行 qty 必须 > 0");
            }
            if (in.getFromLocationId().equals(in.getToLocationId())) {
                throw new WmsException(WmsErrorCode.MOVE_LOCATION_INVALID,
                        "源库位与目标库位不能相同: locationId=" + in.getFromLocationId());
            }
            requireActiveLocation(warehouseId, in.getFromLocationId());
            requireActiveLocation(warehouseId, in.getToLocationId());
            WmsItem item = itemMapper.selectById(in.getItemId());
            if (item == null) {
                throw new ItemNotFoundException(in.getItemId());
            }
        }
    }

    private void requireActiveLocation(Long warehouseId, Long locationId) {
        WmsLocation loc = locationId == null ? null : locationMapper.selectById(locationId);
        if (loc == null || !warehouseId.equals(loc.getWarehouseId())
                || !WmsConstants.LOC_ACTIVE.equals(loc.getStatus())) {
            throw new WmsException(WmsErrorCode.MOVE_LOCATION_INVALID,
                    "库位不可用: warehouseId=" + warehouseId + " locationId=" + locationId);
        }
    }

    private List<WmsMoveLine> insertLines(Long tenantId, Long moveId, List<MoveDtos.MoveLineInput> inputs) {
        List<WmsMoveLine> out = new ArrayList<>();
        int lineNo = 1;
        for (MoveDtos.MoveLineInput in : inputs) {
            WmsMoveLine line = new WmsMoveLine();
            line.setTenantId(tenantId);
            line.setMoveId(moveId);
            line.setLineNo(lineNo++);
            line.setItemId(in.getItemId());
            line.setFromLocationId(in.getFromLocationId());
            line.setToLocationId(in.getToLocationId());
            line.setQty(in.getQty());
            mapper.insertLine(line);
            out.add(line);
        }
        return out;
    }

    private Long resolveTenant(WmsMoveOrder order) {
        return order.getTenantId() != null ? order.getTenantId() : TenantContext.require();
    }

    private MoveDtos.MoveOrderVO toVO(WmsMoveOrder order, List<WmsMoveLine> lines) {
        if (order == null) {
            return null;
        }
        MoveDtos.MoveOrderVO vo = new MoveDtos.MoveOrderVO();
        BeanUtils.copyProperties(order, vo, "lines");
        if (lines != null) {
            List<MoveDtos.MoveLineVO> lvos = new ArrayList<>();
            for (WmsMoveLine line : lines) {
                MoveDtos.MoveLineVO lvo = new MoveDtos.MoveLineVO();
                BeanUtils.copyProperties(line, lvo);
                lvos.add(lvo);
            }
            vo.setLines(lvos);
        }
        return vo;
    }
}
