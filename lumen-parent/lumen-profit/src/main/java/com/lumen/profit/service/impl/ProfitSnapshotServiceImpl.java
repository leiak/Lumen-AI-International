package com.lumen.profit.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lumen.common.api.PageResult;
import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.EventBus;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.profit.ProfitConstants;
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
import com.lumen.profit.service.ProfitCalculator;
import com.lumen.profit.service.ProfitSnapshotService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 利润快照 / 成本分摊 / 分润服务实现（4.56）.
 *
 * <p>口径：收入 = 订单 RECEIVABLE 暂估净额合计；成本 = 成本行本币合计；
 * 公共成本与收入按基线（EQUAL 均分 / CUSTOM 权重）最大余数法分摊到可分摊段；
 * 分润基数为 max(毛利, 0)，按 ACTIVE 规则匹配 SALES/CARRIER 逐条 4 位 HALF_UP.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProfitSnapshotServiceImpl implements ProfitSnapshotService {

    private static final BigDecimal ONE_6 = new BigDecimal("1.000000");

    private final ProfitSnapshotMapper snapshotMapper;
    private final ProfitAllocationItemMapper allocMapper;
    private final ProfitShareItemMapper shareItemMapper;
    private final ProfitShareRuleMapper ruleMapper;
    private final OrderCostItemMapper costMapper;
    private final ProfitViewMapper viewMapper;
    private final NumberGenerator numberGenerator;
    private final EventBus eventBus;

    @Override
    public PageResult<ProfitDtos.SnapshotVO> page(long pageNum, long pageSize, String status,
                                                  Long orderId, String keyword) {
        Page<ProfitSnapshot> p = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<ProfitSnapshot> qw = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            qw.like(ProfitSnapshot::getSnapshotNo, keyword);
        }
        if (status != null && !status.isBlank()) {
            qw.eq(ProfitSnapshot::getStatus, status.trim());
        }
        if (orderId != null) {
            qw.eq(ProfitSnapshot::getOrderId, orderId);
        }
        qw.orderByDesc(ProfitSnapshot::getId);
        Page<ProfitSnapshot> res = snapshotMapper.selectPage(p, qw);
        List<ProfitDtos.SnapshotVO> vos = res.getRecords().stream()
                .map(r -> toVO(r, null, null))
                .toList();
        return PageResult.of(vos, res.getTotal(), pageNum, pageSize);
    }

    @Override
    public ProfitDtos.SnapshotVO getDetail(Long id) {
        ProfitSnapshot snap = requireSnapshot(id);
        List<ProfitAllocationItem> alloc = allocMapper.selectList(new LambdaQueryWrapper<ProfitAllocationItem>()
                .eq(ProfitAllocationItem::getSnapshotId, id)
                .orderByAsc(ProfitAllocationItem::getId));
        List<ProfitShareItem> shares = shareItemMapper.selectList(new LambdaQueryWrapper<ProfitShareItem>()
                .eq(ProfitShareItem::getSnapshotId, id)
                .orderByAsc(ProfitShareItem::getId));
        return toVO(snap, alloc, shares);
    }

    @Override
    @Transactional
    public ProfitDtos.SnapshotVO create(ProfitDtos.CreateSnapshotRequest req) {
        if (req == null || req.getOrderId() == null) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "orderId 不能为空");
        }
        String basis = req.getBasis() == null ? null : req.getBasis().trim();
        if (!ProfitConstants.BASIS_EQUAL.equals(basis) && !ProfitConstants.BASIS_CUSTOM.equals(basis)) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "不支持的分摊基线: " + req.getBasis());
        }
        Long tenant = TenantContext.require();
        ProfitOrderRow order = viewMapper.selectOrder(tenant, req.getOrderId());
        if (order == null) {
            throw new ProfitException(ProfitErrorCode.ORDER_NOT_FOUND, "orderId=" + req.getOrderId());
        }
        List<ProfitSegmentRow> segments = viewMapper.selectSegments(tenant, req.getOrderId());
        if (segments == null || segments.isEmpty()) {
            throw new ProfitException(ProfitErrorCode.NO_SEGMENTS);
        }

        String basisDetail = null;
        if (ProfitConstants.BASIS_CUSTOM.equals(basis)) {
            basisDetail = resolveCustomBasis(req.getShares(), segments);
        }

        ProfitSnapshot snap = new ProfitSnapshot();
        snap.setTenantId(tenant);
        snap.setSnapshotNo(numberGenerator.generate(ProfitConstants.NO_SNAPSHOT));
        snap.setOrderId(req.getOrderId());
        Long existing = snapshotMapper.selectCount(new LambdaQueryWrapper<ProfitSnapshot>()
                .eq(ProfitSnapshot::getOrderId, req.getOrderId()));
        snap.setSnapshotVersion((int) (existing == null ? 0L : existing) + 1);
        snap.setBasis(basis);
        snap.setStatus(ProfitConstants.SNAP_PENDING);
        snap.setRevenueAmount(BigDecimal.ZERO.setScale(ProfitCalculator.SCALE, RoundingMode.HALF_UP));
        snap.setCostAmount(BigDecimal.ZERO.setScale(ProfitCalculator.SCALE, RoundingMode.HALF_UP));
        snap.setGrossProfit(BigDecimal.ZERO.setScale(ProfitCalculator.SCALE, RoundingMode.HALF_UP));
        snap.setGrossMarginPct(BigDecimal.ZERO.setScale(ProfitCalculator.SCALE, RoundingMode.HALF_UP));
        snap.setShareTotal(BigDecimal.ZERO.setScale(ProfitCalculator.SCALE, RoundingMode.HALF_UP));
        snap.setCurrencyCode(normalizeCurrency(order.getSettlementCurrency(), "CNY"));
        snap.setFxRate(order.getLockedExchangeRate() == null
                ? ONE_6 : order.getLockedExchangeRate().setScale(6, RoundingMode.HALF_UP));
        snap.setBasisDetail(basisDetail);
        snap.setRemark(req.getRemark());
        snapshotMapper.insert(snap);
        return toVO(snap, List.of(), List.of());
    }

    @Override
    @Transactional
    public ProfitDtos.SnapshotVO compute(Long id) {
        ProfitSnapshot snap = requireSnapshot(id);
        requireStatus(snap, ProfitConstants.SNAP_PENDING);

        snap.setStatus(ProfitConstants.SNAP_RUNNING);
        snapshotMapper.updateById(snap);

        try {
            Long tenant = snap.getTenantId();
            Long orderId = snap.getOrderId();
            ProfitOrderRow order = viewMapper.selectOrder(tenant, orderId);
            if (order == null) {
                throw new ProfitException(ProfitErrorCode.ORDER_NOT_FOUND, "orderId=" + orderId);
            }
            List<ProfitSegmentRow> segments = viewMapper.selectSegments(tenant, orderId);
            if (segments == null || segments.isEmpty()) {
                throw new ProfitException(ProfitErrorCode.NO_SEGMENTS);
            }
            Map<Long, BigDecimal> weightMap = resolveWeights(snap, segments);
            List<BigDecimal> weights = new ArrayList<>();
            BigDecimal totalWeight = BigDecimal.ZERO;
            for (ProfitSegmentRow seg : segments) {
                BigDecimal w = weightMap.get(seg.getId());
                weights.add(w);
                totalWeight = totalWeight.add(w);
            }

            BigDecimal revenue = viewMapper.sumReceivable(tenant, orderId);
            if (revenue == null) {
                revenue = BigDecimal.ZERO;
            }
            revenue = revenue.setScale(ProfitCalculator.SCALE, RoundingMode.HALF_UP);

            List<OrderCostItem> costItems = costMapper.selectList(new LambdaQueryWrapper<OrderCostItem>()
                    .eq(OrderCostItem::getOrderId, orderId)
                    .orderByAsc(OrderCostItem::getId));
            if (costItems == null) {
                costItems = List.of();
            }
            Set<Long> eligibleIds = new HashSet<>();
            for (ProfitSegmentRow seg : segments) {
                eligibleIds.add(seg.getId());
            }
            Map<Long, BigDecimal> directMap = new HashMap<>();
            BigDecimal sharedPool = BigDecimal.ZERO;
            BigDecimal costTotal = BigDecimal.ZERO;
            for (OrderCostItem ci : costItems) {
                BigDecimal base = ci.getBaseAmount() == null
                        ? BigDecimal.ZERO : ci.getBaseAmount().setScale(ProfitCalculator.SCALE, RoundingMode.HALF_UP);
                costTotal = costTotal.add(base);
                if (ci.getSegmentId() == null) {
                    sharedPool = sharedPool.add(base);
                } else if (eligibleIds.contains(ci.getSegmentId())) {
                    directMap.merge(ci.getSegmentId(), base, BigDecimal::add);
                } else {
                    throw new ProfitException(ProfitErrorCode.SEGMENT_NOT_FOUND,
                            "成本项关联段不存在或已取消: " + ci.getCostNo());
                }
            }
            costTotal = costTotal.setScale(ProfitCalculator.SCALE, RoundingMode.HALF_UP);
            sharedPool = sharedPool.setScale(ProfitCalculator.SCALE, RoundingMode.HALF_UP);

            List<BigDecimal> revenueAlloc = ProfitCalculator.allocate(revenue, weights);
            List<BigDecimal> sharedAlloc = ProfitCalculator.allocate(sharedPool, weights);

            List<ProfitAllocationItem> allocItems = new ArrayList<>();
            for (int i = 0; i < segments.size(); i++) {
                ProfitSegmentRow seg = segments.get(i);
                BigDecimal w = weights.get(i);
                BigDecimal direct = directMap.getOrDefault(seg.getId(),
                        BigDecimal.ZERO.setScale(ProfitCalculator.SCALE, RoundingMode.HALF_UP));
                BigDecimal shared = sharedAlloc.get(i);
                BigDecimal costAllocated = direct.add(shared)
                        .setScale(ProfitCalculator.SCALE, RoundingMode.HALF_UP);
                BigDecimal gross = revenueAlloc.get(i).subtract(costAllocated)
                        .setScale(ProfitCalculator.SCALE, RoundingMode.HALF_UP);

                ProfitAllocationItem item = new ProfitAllocationItem();
                item.setTenantId(tenant);
                item.setSnapshotId(snap.getId());
                item.setSegmentId(seg.getId());
                item.setSegmentNoLabel(seg.getSegmentNoLabel());
                item.setSegmentMode(seg.getSegmentMode());
                item.setBasisValue(w);
                item.setRatio(ProfitCalculator.ratio(w, totalWeight));
                item.setRevenueAllocated(revenueAlloc.get(i));
                item.setDirectCost(direct);
                item.setSharedCost(shared);
                item.setCostAllocated(costAllocated);
                item.setGrossProfit(gross);
                allocMapper.insert(item);
                allocItems.add(item);
            }

            BigDecimal grossProfit = revenue.subtract(costTotal)
                    .setScale(ProfitCalculator.SCALE, RoundingMode.HALF_UP);
            BigDecimal marginPct = ProfitCalculator.marginPct(revenue, grossProfit);
            BigDecimal shareBase = grossProfit.signum() > 0
                    ? grossProfit : BigDecimal.ZERO.setScale(ProfitCalculator.SCALE, RoundingMode.HALF_UP);

            List<ProfitShareRule> activeRules = ruleMapper.selectList(new LambdaQueryWrapper<ProfitShareRule>()
                    .eq(ProfitShareRule::getStatus, ProfitConstants.RULE_ACTIVE)
                    .orderByAsc(ProfitShareRule::getId));
            if (activeRules == null) {
                activeRules = List.of();
            }
            Set<Long> carrierIds = new HashSet<>();
            for (ProfitSegmentRow seg : segments) {
                if (seg.getCarrierId() != null) {
                    carrierIds.add(seg.getCarrierId());
                }
            }
            List<ProfitShareRule> matched = new ArrayList<>();
            BigDecimal rateSum = BigDecimal.ZERO;
            for (ProfitShareRule rule : activeRules) {
                boolean applies = false;
                if (ProfitConstants.PARTNER_SALES.equals(rule.getPartnerType())) {
                    applies = order.getSalesId() != null && order.getSalesId().equals(rule.getPartnerId());
                } else if (ProfitConstants.PARTNER_CARRIER.equals(rule.getPartnerType())) {
                    applies = rule.getPartnerId() != null && carrierIds.contains(rule.getPartnerId());
                }
                if (applies) {
                    matched.add(rule);
                    rateSum = rateSum.add(rule.getShareRate());
                }
            }
            if (rateSum.compareTo(BigDecimal.ONE) > 0) {
                throw new ProfitException(ProfitErrorCode.SHARE_RATE_EXCEEDED);
            }

            List<ProfitShareItem> shareItems = new ArrayList<>();
            BigDecimal shareTotal = BigDecimal.ZERO;
            for (ProfitShareRule rule : matched) {
                BigDecimal amount = ProfitCalculator.shareAmount(shareBase, rule.getShareRate());
                ProfitShareItem si = new ProfitShareItem();
                si.setTenantId(tenant);
                si.setSnapshotId(snap.getId());
                si.setRuleId(rule.getId());
                si.setPartnerType(rule.getPartnerType());
                si.setPartnerId(rule.getPartnerId());
                si.setShareBase(shareBase);
                si.setShareRate(rule.getShareRate());
                si.setShareAmount(amount);
                shareItemMapper.insert(si);
                shareItems.add(si);
                shareTotal = shareTotal.add(amount);
            }
            shareTotal = shareTotal.setScale(ProfitCalculator.SCALE, RoundingMode.HALF_UP);

            snap.setRevenueAmount(revenue);
            snap.setCostAmount(costTotal);
            snap.setGrossProfit(grossProfit);
            snap.setGrossMarginPct(marginPct);
            snap.setShareTotal(shareTotal);
            snap.setCurrencyCode(normalizeCurrency(order.getSettlementCurrency(), "CNY"));
            snap.setFxRate(order.getLockedExchangeRate() == null
                    ? ONE_6 : order.getLockedExchangeRate().setScale(6, RoundingMode.HALF_UP));
            snap.setStatus(ProfitConstants.SNAP_COMPLETED);
            snap.setFailReason(null);
            snap.setComputedAt(LocalDateTime.now());
            snapshotMapper.updateById(snap);

            eventBus.publish(ProfitEvent.completed(tenant, snap.getId(), orderId, revenue, costTotal,
                    grossProfit, shareTotal, allocItems.size()));
            if (shareTotal.signum() > 0) {
                eventBus.publish(ProfitEvent.shared(tenant, snap.getId(), orderId,
                        shareTotal, shareItems.size()));
            }
            return toVO(snap, allocItems, shareItems);
        } catch (RuntimeException e) {
            log.warn("profit snapshot {} compute failed: {}", id, e.getMessage());
            try {
                allocMapper.delete(new LambdaQueryWrapper<ProfitAllocationItem>()
                        .eq(ProfitAllocationItem::getSnapshotId, id));
            } catch (RuntimeException cleanup) {
                log.warn("cleanup profit allocation items for snapshot {} failed: {}", id, cleanup.getMessage());
            }
            try {
                shareItemMapper.delete(new LambdaQueryWrapper<ProfitShareItem>()
                        .eq(ProfitShareItem::getSnapshotId, id));
            } catch (RuntimeException cleanup) {
                log.warn("cleanup profit share items for snapshot {} failed: {}", id, cleanup.getMessage());
            }
            String reason = e.getMessage() == null || e.getMessage().isBlank()
                    ? e.getClass().getSimpleName() : e.getMessage();
            if (reason.length() > 255) {
                reason = reason.substring(0, 255);
            }
            snap.setStatus(ProfitConstants.SNAP_FAILED);
            snap.setFailReason(reason);
            snap.setComputedAt(LocalDateTime.now());
            snapshotMapper.updateById(snap);
            eventBus.publish(ProfitEvent.failed(snap.getTenantId(), id, snap.getOrderId(), reason));
            return toVO(snap, List.of(), List.of());
        }
    }

    // ------------------------------------------------------------------ helpers

    private static String resolveCustomBasis(List<ProfitDtos.ShareWeight> shares,
                                             List<ProfitSegmentRow> segments) {
        if (shares == null || shares.isEmpty()) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "CUSTOM 分摊基线需要提供 shares");
        }
        Set<Long> eligibleIds = new HashSet<>();
        for (ProfitSegmentRow seg : segments) {
            eligibleIds.add(seg.getId());
        }
        Map<Long, BigDecimal> weights = new LinkedHashMap<>();
        for (ProfitDtos.ShareWeight sw : shares) {
            if (sw == null || sw.getSegmentId() == null || sw.getWeight() == null) {
                throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "分摊权重不完整");
            }
            if (!eligibleIds.contains(sw.getSegmentId())) {
                throw new ProfitException(ProfitErrorCode.SEGMENT_NOT_FOUND,
                        "segmentId=" + sw.getSegmentId());
            }
            if (weights.containsKey(sw.getSegmentId())) {
                throw new ProfitException(ProfitErrorCode.PARAM_INVALID,
                        "分摊段重复: " + sw.getSegmentId());
            }
            weights.put(sw.getSegmentId(), ProfitCalculator.normalizeWeight(sw.getWeight()));
        }
        for (ProfitSegmentRow seg : segments) {
            if (!weights.containsKey(seg.getId())) {
                throw new ProfitException(ProfitErrorCode.PARAM_INVALID,
                        "分摊权重未覆盖段: " + seg.getId());
            }
        }
        return ProfitCalculator.encodeBasis(weights);
    }

    private static Map<Long, BigDecimal> resolveWeights(ProfitSnapshot snap, List<ProfitSegmentRow> segments) {
        Map<Long, BigDecimal> out = new LinkedHashMap<>();
        if (ProfitConstants.BASIS_EQUAL.equals(snap.getBasis())) {
            BigDecimal one = BigDecimal.ONE.setScale(ProfitCalculator.SCALE, RoundingMode.HALF_UP);
            for (ProfitSegmentRow seg : segments) {
                out.put(seg.getId(), one);
            }
            return out;
        }
        if (!ProfitConstants.BASIS_CUSTOM.equals(snap.getBasis())) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "不支持的分摊基线: " + snap.getBasis());
        }
        Map<Long, BigDecimal> parsed = ProfitCalculator.parseBasis(snap.getBasisDetail());
        for (ProfitSegmentRow seg : segments) {
            BigDecimal w = parsed.get(seg.getId());
            if (w == null) {
                throw new ProfitException(ProfitErrorCode.SEGMENT_NOT_FOUND,
                        "自定义分摊权重缺失: segmentId=" + seg.getId());
            }
            out.put(seg.getId(), w);
        }
        return out;
    }

    private ProfitSnapshot requireSnapshot(Long id) {
        if (id == null) {
            throw new ProfitException(ProfitErrorCode.SNAPSHOT_NOT_FOUND);
        }
        ProfitSnapshot snap = snapshotMapper.selectById(id);
        if (snap == null) {
            throw new ProfitException(ProfitErrorCode.SNAPSHOT_NOT_FOUND);
        }
        return snap;
    }

    private static void requireStatus(ProfitSnapshot snap, String expected) {
        if (!expected.equals(snap.getStatus())) {
            throw new ProfitException(ProfitErrorCode.SNAPSHOT_STATE_INVALID,
                    "利润快照当前状态 " + snap.getStatus() + " 不允许该操作");
        }
    }

    private static String normalizeCurrency(String raw, String dflt) {
        if (raw == null || raw.isBlank()) {
            return dflt;
        }
        return raw.trim().toUpperCase();
    }

    private static ProfitDtos.SnapshotVO toVO(ProfitSnapshot snap, List<ProfitAllocationItem> alloc,
                                              List<ProfitShareItem> shares) {
        ProfitDtos.SnapshotVO vo = new ProfitDtos.SnapshotVO();
        BeanUtils.copyProperties(snap, vo);
        BigDecimal gp = snap.getGrossProfit() == null
                ? BigDecimal.ZERO : snap.getGrossProfit();
        BigDecimal st = snap.getShareTotal() == null
                ? BigDecimal.ZERO : snap.getShareTotal();
        vo.setRetainedProfit(gp.subtract(st).setScale(ProfitCalculator.SCALE, RoundingMode.HALF_UP));
        if (alloc != null) {
            vo.setAllocationItems(alloc.stream().map(ProfitSnapshotServiceImpl::toAllocVO).toList());
        }
        if (shares != null) {
            vo.setShareItems(shares.stream().map(ProfitSnapshotServiceImpl::toShareVO).toList());
        }
        return vo;
    }

    private static ProfitDtos.AllocationItemVO toAllocVO(ProfitAllocationItem item) {
        ProfitDtos.AllocationItemVO vo = new ProfitDtos.AllocationItemVO();
        BeanUtils.copyProperties(item, vo);
        return vo;
    }

    private static ProfitDtos.ShareItemVO toShareVO(ProfitShareItem item) {
        ProfitDtos.ShareItemVO vo = new ProfitDtos.ShareItemVO();
        BeanUtils.copyProperties(item, vo);
        return vo;
    }
}
