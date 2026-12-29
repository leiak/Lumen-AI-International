package com.lumen.wms.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lumen.common.api.PageResult;
import com.lumen.common.tenant.TenantContext;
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
import com.lumen.wms.service.StockCountService;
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
 * 盘点单服务实现（4.54）.
 *
 * <p>口径：不做库存冻结/锁定，采用 {@code start} 时刻账面快照（book_qty），
 * {@code adjust} 按 {@code actual - book} 差额调账；{@code close} 仅零差异允许.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StockCountServiceImpl implements StockCountService {

    private final WmsStockCountMapper mapper;
    private final WmsInventoryMapper inventoryMapper;
    private final WmsLocationMapper locationMapper;
    private final WmsItemMapper itemMapper;
    private final WmsWarehouseMapper warehouseMapper;
    private final WmsInventoryService inventoryService;
    private final NumberGenerator numberGenerator;
    private final EventBus eventBus;

    @Override
    public PageResult<StockCountDtos.StockCountVO> page(long pageNum, long pageSize, String keyword,
                                                        Long warehouseId, String status) {
        Page<WmsStockCount> p = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<WmsStockCount> qw = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            qw.like(WmsStockCount::getCountNo, keyword);
        }
        if (warehouseId != null) {
            qw.eq(WmsStockCount::getWarehouseId, warehouseId);
        }
        if (status != null && !status.isBlank()) {
            qw.eq(WmsStockCount::getStatus, status);
        }
        qw.orderByDesc(WmsStockCount::getId);
        Page<WmsStockCount> res = mapper.selectPage(p, qw);
        List<StockCountDtos.StockCountVO> vos = res.getRecords().stream()
                .map(c -> toVO(c, null))
                .toList();
        return PageResult.of(vos, res.getTotal(), pageNum, pageSize);
    }

    @Override
    public StockCountDtos.StockCountVO getById(Long id) {
        return toVO(requireCount(id), null);
    }

    @Override
    public StockCountDtos.StockCountVO getDetail(Long id) {
        WmsStockCount count = requireCount(id);
        return toVO(count, mapper.selectLinesByCountId(id));
    }

    @Override
    @Transactional
    public StockCountDtos.StockCountVO create(StockCountDtos.CreateStockCountRequest req) {
        if (req == null || req.getWarehouseId() == null) {
            throw new WarehouseNotFoundException((Long) null);
        }
        Long warehouseId = req.getWarehouseId();
        WmsWarehouse wh = warehouseMapper.selectById(warehouseId);
        if (wh == null) {
            throw new WarehouseNotFoundException(warehouseId);
        }
        if (req.getScopeLocationId() != null) {
            WmsLocation loc = locationMapper.selectById(req.getScopeLocationId());
            if (loc == null || !warehouseId.equals(loc.getWarehouseId())
                    || !WmsConstants.LOC_ACTIVE.equals(loc.getStatus())) {
                throw new WmsException(WmsErrorCode.STOCK_COUNT_SCOPE_INVALID,
                        "盘点范围库位不可用: locationId=" + req.getScopeLocationId());
            }
        }
        if (req.getScopeItemId() != null) {
            WmsItem item = itemMapper.selectById(req.getScopeItemId());
            if (item == null) {
                throw new WmsException(WmsErrorCode.STOCK_COUNT_SCOPE_INVALID,
                        "盘点范围货品不存在: itemId=" + req.getScopeItemId());
            }
        }

        WmsStockCount count = new WmsStockCount();
        count.setTenantId(TenantContext.require());
        count.setCountNo(numberGenerator.generate(WmsConstants.NO_COUNT));
        count.setWarehouseId(warehouseId);
        count.setScopeLocationId(req.getScopeLocationId());
        count.setScopeItemId(req.getScopeItemId());
        count.setStatus(WmsConstants.COUNT_DRAFT);
        count.setRemark(req.getRemark());
        mapper.insert(count);
        return toVO(count, null);
    }

    @Override
    @Transactional
    public StockCountDtos.StockCountVO start(Long id) {
        WmsStockCount count = requireCount(id);
        mustStatus(count, WmsConstants.COUNT_DRAFT, "开始盘点");

        LambdaQueryWrapper<WmsInventory> qw = new LambdaQueryWrapper<>();
        qw.eq(WmsInventory::getWarehouseId, count.getWarehouseId());
        qw.gt(WmsInventory::getQty, BigDecimal.ZERO);
        if (count.getScopeLocationId() != null) {
            qw.eq(WmsInventory::getLocationId, count.getScopeLocationId());
        }
        if (count.getScopeItemId() != null) {
            qw.eq(WmsInventory::getItemId, count.getScopeItemId());
        }
        qw.orderByAsc(WmsInventory::getLocationId).orderByAsc(WmsInventory::getItemId);
        List<WmsInventory> invs = inventoryMapper.selectList(qw);
        if (invs == null || invs.isEmpty()) {
            throw new WmsException(WmsErrorCode.STOCK_COUNT_NO_LINES,
                    "盘点范围内无可盘点库存行: id=" + id);
        }

        Long tenantId = resolveTenant(count);
        int lineNo = 1;
        List<WmsStockCountLine> lines = new ArrayList<>();
        for (WmsInventory inv : invs) {
            WmsStockCountLine line = new WmsStockCountLine();
            line.setTenantId(tenantId);
            line.setCountId(id);
            line.setLineNo(lineNo++);
            line.setLocationId(inv.getLocationId());
            line.setItemId(inv.getItemId());
            line.setBookQty(inv.getQty());
            line.setActualQty(null);
            line.setDiffQty(null);
            mapper.insertLine(line);
            lines.add(line);
        }

        count.setStatus(WmsConstants.COUNT_COUNTING);
        count.setStartedAt(LocalDateTime.now());
        mapper.updateById(count);
        log.info("[wms.count] started: id={} lines={}", id, lines.size());
        return toVO(count, lines);
    }

    @Override
    @Transactional
    public StockCountDtos.StockCountVO addLine(Long id, StockCountDtos.AddCountLineRequest req) {
        WmsStockCount count = requireCount(id);
        mustStatus(count, WmsConstants.COUNT_COUNTING, "补录盘点行");
        if (req == null || req.getLocationId() == null || req.getItemId() == null) {
            throw new WmsException(WmsErrorCode.STOCK_COUNT_SCOPE_INVALID, "补行缺少库位或货品");
        }
        Long warehouseId = count.getWarehouseId();
        WmsLocation loc = locationMapper.selectById(req.getLocationId());
        if (loc == null || !warehouseId.equals(loc.getWarehouseId())
                || !WmsConstants.LOC_ACTIVE.equals(loc.getStatus())) {
            throw new WmsException(WmsErrorCode.STOCK_COUNT_SCOPE_INVALID,
                    "库位不可用: locationId=" + req.getLocationId());
        }
        WmsItem item = itemMapper.selectById(req.getItemId());
        if (item == null) {
            throw new WmsException(WmsErrorCode.STOCK_COUNT_SCOPE_INVALID,
                    "货品不存在: itemId=" + req.getItemId());
        }
        if (count.getScopeLocationId() != null
                && !count.getScopeLocationId().equals(req.getLocationId())) {
            throw new WmsException(WmsErrorCode.STOCK_COUNT_SCOPE_INVALID,
                    "库位超出盘点范围: locationId=" + req.getLocationId());
        }
        if (count.getScopeItemId() != null
                && !count.getScopeItemId().equals(req.getItemId())) {
            throw new WmsException(WmsErrorCode.STOCK_COUNT_SCOPE_INVALID,
                    "货品超出盘点范围: itemId=" + req.getItemId());
        }

        List<WmsStockCountLine> existing = mapper.selectLinesByCountId(id);
        List<WmsStockCountLine> lines = existing == null
                ? new ArrayList<>() : new ArrayList<>(existing);
        for (WmsStockCountLine l : lines) {
            if (l.getLocationId().equals(req.getLocationId())
                    && l.getItemId().equals(req.getItemId())) {
                throw new WmsException(WmsErrorCode.STOCK_COUNT_DUPLICATE_LINE,
                        "盘点行已存在: locationId=" + req.getLocationId()
                                + " itemId=" + req.getItemId());
            }
        }

        Integer maxNo = mapper.nextMaxLineNo(id);
        int nextNo = (maxNo == null ? 0 : maxNo) + 1;
        WmsStockCountLine line = new WmsStockCountLine();
        line.setTenantId(resolveTenant(count));
        line.setCountId(id);
        line.setLineNo(nextNo);
        line.setLocationId(req.getLocationId());
        line.setItemId(req.getItemId());
        line.setBookQty(BigDecimal.ZERO);
        line.setActualQty(req.getActualQty());
        line.setDiffQty(null);
        line.setRemark(req.getRemark());
        mapper.insertLine(line);
        lines.add(line);
        log.info("[wms.count] line added: id={} line={} loc={} item={}",
                id, line.getLineNo(), line.getLocationId(), line.getItemId());
        return toVO(count, lines);
    }

    @Override
    @Transactional
    public StockCountDtos.StockCountVO updateLine(Long id, Long lineId,
                                                  StockCountDtos.UpdateCountLineRequest req) {
        WmsStockCount count = requireCount(id);
        mustStatus(count, WmsConstants.COUNT_COUNTING, "录入实盘数");
        List<WmsStockCountLine> lines = mapper.selectLinesByCountId(id);
        WmsStockCountLine target = null;
        if (lines != null) {
            for (WmsStockCountLine l : lines) {
                if (l.getId() != null && l.getId().equals(lineId)) {
                    target = l;
                    break;
                }
            }
        }
        if (target == null) {
            throw new WmsException(WmsErrorCode.STOCK_COUNT_LINE_NOT_FOUND,
                    "盘点行未找到: id=" + id + " lineId=" + lineId);
        }
        if (req == null || req.getActualQty() == null) {
            throw new WmsException(WmsErrorCode.STOCK_COUNT_UNCOUNTED,
                    "实盘数不能为空: lineId=" + lineId);
        }
        target.setActualQty(req.getActualQty());
        target.setRemark(req.getRemark());
        mapper.updateLineById(target);
        return toVO(count, lines);
    }

    @Override
    @Transactional
    public StockCountDtos.StockCountVO submit(Long id) {
        WmsStockCount count = requireCount(id);
        mustStatus(count, WmsConstants.COUNT_COUNTING, "提交盘点");
        List<WmsStockCountLine> lines = mapper.selectLinesByCountId(id);
        if (lines == null || lines.isEmpty()) {
            throw new WmsException(WmsErrorCode.STOCK_COUNT_NO_LINES,
                    "盘点单没有盘点行: id=" + id);
        }
        for (WmsStockCountLine l : lines) {
            if (l.getActualQty() == null) {
                throw new WmsException(WmsErrorCode.STOCK_COUNT_UNCOUNTED,
                        "存在未录入实盘数的盘点行: lineId=" + l.getId());
            }
        }
        for (WmsStockCountLine l : lines) {
            BigDecimal book = l.getBookQty() == null ? BigDecimal.ZERO : l.getBookQty();
            l.setDiffQty(l.getActualQty().subtract(book));
            mapper.updateLineById(l);
        }
        count.setStatus(WmsConstants.COUNT_SUBMITTED);
        count.setSubmittedAt(LocalDateTime.now());
        mapper.updateById(count);
        log.info("[wms.count] submitted: id={} lines={}", id, lines.size());
        return toVO(count, lines);
    }

    @Override
    @Transactional
    public StockCountDtos.StockCountVO adjust(Long id) {
        WmsStockCount count = requireCount(id);
        mustStatus(count, WmsConstants.COUNT_SUBMITTED, "差异调整");
        List<WmsStockCountLine> lines = mapper.selectLinesByCountId(id);
        List<WmsStockCountLine> diffLines = new ArrayList<>();
        if (lines != null) {
            for (WmsStockCountLine l : lines) {
                if (l.getDiffQty() != null && l.getDiffQty().signum() != 0) {
                    diffLines.add(l);
                }
            }
        }
        if (diffLines.isEmpty()) {
            throw new WmsException(WmsErrorCode.STOCK_COUNT_NO_DIFF,
                    "盘点无差异，无需调整: id=" + id);
        }
        BigDecimal totalDiff = BigDecimal.ZERO;
        for (WmsStockCountLine l : diffLines) {
            inventoryService.adjustDelta(count.getWarehouseId(), l.getLocationId(),
                    l.getItemId(), l.getDiffQty());
            totalDiff = totalDiff.add(l.getDiffQty());
        }
        count.setStatus(WmsConstants.COUNT_ADJUSTED);
        count.setAdjustedAt(LocalDateTime.now());
        mapper.updateById(count);
        eventBus.publish(WmsOperationEvent.countAdjusted(
                resolveTenant(count), count.getId(), count.getWarehouseId(),
                diffLines.size(), totalDiff));
        log.info("[wms.count] adjusted: id={} diffLines={} totalDiff={}",
                id, diffLines.size(), totalDiff);
        return toVO(count, lines);
    }

    @Override
    @Transactional
    public StockCountDtos.StockCountVO close(Long id) {
        WmsStockCount count = requireCount(id);
        mustStatus(count, WmsConstants.COUNT_SUBMITTED, "关单");
        List<WmsStockCountLine> lines = mapper.selectLinesByCountId(id);
        if (lines != null) {
            for (WmsStockCountLine l : lines) {
                if (l.getDiffQty() != null && l.getDiffQty().signum() != 0) {
                    throw new WmsException(WmsErrorCode.STOCK_COUNT_HAS_DIFF,
                            "存在差异，不能直接关闭: id=" + id + " lineId=" + l.getId());
                }
            }
        }
        count.setStatus(WmsConstants.COUNT_CLOSED);
        count.setClosedAt(LocalDateTime.now());
        mapper.updateById(count);
        log.info("[wms.count] closed: id={}", id);
        return toVO(count, lines);
    }

    @Override
    @Transactional
    public StockCountDtos.StockCountVO cancel(Long id) {
        WmsStockCount count = requireCount(id);
        if (!WmsConstants.COUNT_DRAFT.equals(count.getStatus())
                && !WmsConstants.COUNT_COUNTING.equals(count.getStatus())) {
            throw new IllegalNoteStateException(
                    "仅 DRAFT/COUNTING 盘点单可取消: id=" + id + " status=" + count.getStatus());
        }
        count.setStatus(WmsConstants.COUNT_CANCELLED);
        count.setCancelledAt(LocalDateTime.now());
        mapper.updateById(count);
        return toVO(count, null);
    }

    // ====================================================================
    // helpers
    // ====================================================================

    private WmsStockCount requireCount(Long id) {
        WmsStockCount count = id == null ? null : mapper.selectById(id);
        if (count == null) {
            throw new WmsException(WmsErrorCode.STOCK_COUNT_NOT_FOUND, "盘点单未找到: id=" + id);
        }
        return count;
    }

    private void mustStatus(WmsStockCount count, String expected, String action) {
        if (!expected.equals(count.getStatus())) {
            throw new IllegalNoteStateException(
                    "盘点单状态应为 " + expected + " 才能" + action
                            + ": id=" + count.getId() + " status=" + count.getStatus());
        }
    }

    private Long resolveTenant(WmsStockCount count) {
        return count.getTenantId() != null ? count.getTenantId() : TenantContext.require();
    }

    private StockCountDtos.StockCountVO toVO(WmsStockCount count, List<WmsStockCountLine> lines) {
        if (count == null) {
            return null;
        }
        StockCountDtos.StockCountVO vo = new StockCountDtos.StockCountVO();
        BeanUtils.copyProperties(count, vo, "lines");
        if (lines != null) {
            List<StockCountDtos.StockCountLineVO> lvos = new ArrayList<>();
            for (WmsStockCountLine line : lines) {
                StockCountDtos.StockCountLineVO lvo = new StockCountDtos.StockCountLineVO();
                BeanUtils.copyProperties(line, lvo);
                lvos.add(lvo);
            }
            vo.setLines(lvos);
        }
        return vo;
    }
}
