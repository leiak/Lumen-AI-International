package com.lumen.profit.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lumen.common.api.PageResult;
import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.EventBus;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.profit.ProfitConstants;
import com.lumen.profit.ProfitErrorCode;
import com.lumen.profit.ProfitException;
import com.lumen.profit.dto.ProfitDtos;
import com.lumen.profit.entity.ProfitSettlement;
import com.lumen.profit.entity.ProfitSettlementLine;
import com.lumen.profit.entity.ProfitShareItem;
import com.lumen.profit.entity.ProfitSnapshot;
import com.lumen.profit.event.ProfitEvent;
import com.lumen.profit.mapper.ProfitSettlementLineMapper;
import com.lumen.profit.mapper.ProfitSettlementMapper;
import com.lumen.profit.mapper.ProfitShareItemMapper;
import com.lumen.profit.mapper.ProfitSnapshotMapper;
import com.lumen.profit.service.ProfitSettlementService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 分润结算单服务实现（4.63）. */
@Service
@RequiredArgsConstructor
public class ProfitSettlementServiceImpl implements ProfitSettlementService {

    private final ProfitSettlementMapper settlementMapper;
    private final ProfitSettlementLineMapper lineMapper;
    private final ProfitShareItemMapper shareItemMapper;
    private final ProfitSnapshotMapper snapshotMapper;
    private final NumberGenerator numberGenerator;
    private final EventBus eventBus;

    @Override
    public PageResult<ProfitDtos.SettlementVO> page(long pageNum, long pageSize, String status,
                                                    String partnerType, String keyword) {
        Page<ProfitSettlement> p = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<ProfitSettlement> qw = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            qw.like(ProfitSettlement::getSettlementNo, keyword.trim());
        }
        if (status != null && !status.isBlank()) {
            qw.eq(ProfitSettlement::getStatus, status.trim());
        }
        if (partnerType != null && !partnerType.isBlank()) {
            qw.eq(ProfitSettlement::getPartnerType, partnerType.trim());
        }
        qw.orderByDesc(ProfitSettlement::getId);
        Page<ProfitSettlement> res = settlementMapper.selectPage(p, qw);
        List<ProfitDtos.SettlementVO> vos = res.getRecords().stream()
                .map(r -> toVO(r, null))
                .toList();
        return PageResult.of(vos, res.getTotal(), pageNum, pageSize);
    }

    @Override
    public ProfitDtos.SettlementVO getDetail(Long id) {
        ProfitSettlement s = require(id);
        List<ProfitSettlementLine> lines = lineMapper.selectList(new LambdaQueryWrapper<ProfitSettlementLine>()
                .eq(ProfitSettlementLine::getSettlementId, id)
                .orderByAsc(ProfitSettlementLine::getId));
        return toVO(s, lines);
    }

    @Override
    @Transactional
    public ProfitDtos.SettlementVO create(ProfitDtos.CreateSettlementRequest req, Long operatorId) {
        if (req == null) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "请求体不能为空");
        }
        String partnerType = req.getPartnerType() == null ? null : req.getPartnerType().trim();
        if (!ProfitConstants.PARTNER_CARRIER.equals(partnerType)
                && !ProfitConstants.PARTNER_SALES.equals(partnerType)) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "不支持的合作方类型: " + req.getPartnerType());
        }
        if (req.getPartnerId() == null || req.getPartnerId() <= 0) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "partnerId 必须为正整数");
        }
        Long tenant = TenantContext.require();

        // 1) 候选快照：COMPLETED（snapshotIds 给定则过滤并校验租户/状态）
        Map<Long, ProfitSnapshot> snapMap;
        if (req.getSnapshotIds() != null && !req.getSnapshotIds().isEmpty()) {
            List<ProfitSnapshot> snaps = snapshotMapper.selectBatchIds(req.getSnapshotIds()).stream()
                    .filter(s -> Objects.equals(s.getTenantId(), tenant))
                    .filter(s -> ProfitConstants.SNAP_COMPLETED.equals(s.getStatus()))
                    .toList();
            snapMap = snaps.stream().collect(Collectors.toMap(ProfitSnapshot::getId, Function.identity(),
                    (a, b) -> a, java.util.LinkedHashMap::new));
        } else {
            List<ProfitSnapshot> snaps = snapshotMapper.selectList(new LambdaQueryWrapper<ProfitSnapshot>()
                    .eq(ProfitSnapshot::getTenantId, tenant)
                    .eq(ProfitSnapshot::getStatus, ProfitConstants.SNAP_COMPLETED));
            snapMap = snaps.stream().collect(Collectors.toMap(ProfitSnapshot::getId, Function.identity(),
                    (a, b) -> a, java.util.LinkedHashMap::new));
        }
        if (snapMap.isEmpty()) {
            throw new ProfitException(ProfitErrorCode.SETTLEMENT_EMPTY);
        }

        // 2) 候选分润明细
        List<ProfitShareItem> items = shareItemMapper.selectList(new LambdaQueryWrapper<ProfitShareItem>()
                .eq(ProfitShareItem::getTenantId, tenant)
                .eq(ProfitShareItem::getPartnerType, partnerType)
                .eq(ProfitShareItem::getPartnerId, req.getPartnerId())
                .in(ProfitShareItem::getSnapshotId, snapMap.keySet()));
        if (items.isEmpty()) {
            throw new ProfitException(ProfitErrorCode.SETTLEMENT_EMPTY);
        }

        // 3) 排除已被未取消结算行占用的明细（deleted=0 自动过滤）
        Set<Long> settledItemIds = lineMapper.selectList(new LambdaQueryWrapper<ProfitSettlementLine>()
                        .in(ProfitSettlementLine::getShareItemId,
                                items.stream().map(ProfitShareItem::getId).toList()))
                .stream().map(ProfitSettlementLine::getShareItemId)
                .collect(Collectors.toSet());
        List<ProfitShareItem> candidates = items.stream()
                .filter(i -> !settledItemIds.contains(i.getId()))
                .toList();
        if (candidates.isEmpty()) {
            throw new ProfitException(ProfitErrorCode.SETTLEMENT_EMPTY);
        }

        // 4) 币种一致性（取明细对应快照的币种）
        Set<String> currencies = candidates.stream()
                .map(i -> snapMap.get(i.getSnapshotId()).getCurrencyCode())
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (currencies.size() > 1) {
            throw new ProfitException(ProfitErrorCode.SETTLEMENT_CURRENCY_MIXED,
                    "候选明细涉及币种: " + currencies);
        }
        String currency = currencies.iterator().next();

        // 5) 结算单 + 明细行
        BigDecimal total = candidates.stream()
                .map(ProfitShareItem::getShareAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        Set<Long> snapshotIds = candidates.stream()
                .map(ProfitShareItem::getSnapshotId)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        ProfitSettlement s = new ProfitSettlement();
        s.setTenantId(tenant);
        s.setSettlementNo(numberGenerator.generate(ProfitConstants.NO_SETTLEMENT));
        s.setPartnerType(partnerType);
        s.setPartnerId(req.getPartnerId());
        s.setSnapshotCount(snapshotIds.size());
        s.setShareTotal(total);
        s.setCurrencyCode(currency);
        s.setStatus(ProfitConstants.SETTLE_DRAFT);
        s.setCreatedBy(operatorId);
        settlementMapper.insert(s);

        List<ProfitSettlementLine> lines = new ArrayList<>(candidates.size());
        for (ProfitShareItem item : candidates) {
            ProfitSnapshot snap = snapMap.get(item.getSnapshotId());
            ProfitSettlementLine line = new ProfitSettlementLine();
            line.setTenantId(tenant);
            line.setSettlementId(s.getId());
            line.setShareItemId(item.getId());
            line.setSnapshotId(item.getSnapshotId());
            line.setOrderId(snap.getOrderId());
            line.setSnapshotNo(snap.getSnapshotNo());
            line.setRuleId(item.getRuleId());
            line.setPartnerType(item.getPartnerType());
            line.setPartnerId(item.getPartnerId());
            line.setShareBase(item.getShareBase());
            line.setShareRate(item.getShareRate());
            line.setShareAmount(item.getShareAmount());
            line.setCurrencyCode(currency);
            lineMapper.insert(line);
            lines.add(line);
        }

        eventBus.publish(ProfitEvent.settlementCreated(tenant, s.getId(), s.getSettlementNo(),
                partnerType, req.getPartnerId(), total, lines.size()));
        return toVO(s, lines);
    }

    @Override
    @Transactional
    public ProfitDtos.SettlementVO confirm(Long id, Long operatorId) {
        ProfitSettlement s = require(id);
        if (!ProfitConstants.SETTLE_DRAFT.equals(s.getStatus())) {
            throw new ProfitException(ProfitErrorCode.SETTLEMENT_STATE_INVALID,
                    "当前状态 " + s.getStatus() + " 不允许对账确认");
        }
        ProfitSettlement upd = new ProfitSettlement();
        upd.setStatus(ProfitConstants.SETTLE_CONFIRMED);
        upd.setConfirmedAt(LocalDateTime.now());
        upd.setConfirmedBy(operatorId);
        int rows = settlementMapper.update(upd, new LambdaUpdateWrapper<ProfitSettlement>()
                .eq(ProfitSettlement::getId, id)
                .eq(ProfitSettlement::getTenantId, s.getTenantId())
                .eq(ProfitSettlement::getStatus, ProfitConstants.SETTLE_DRAFT));
        if (rows == 0) {
            throw new ProfitException(ProfitErrorCode.SETTLEMENT_STATE_INVALID, "状态已变更，请刷新后重试");
        }
        s.setStatus(ProfitConstants.SETTLE_CONFIRMED);
        s.setConfirmedAt(upd.getConfirmedAt());
        s.setConfirmedBy(operatorId);
        eventBus.publish(ProfitEvent.settlementConfirmed(s.getTenantId(), s.getId(), s.getSettlementNo(), operatorId));
        return toVO(s, null);
    }

    @Override
    @Transactional
    public ProfitDtos.SettlementVO pay(Long id, ProfitDtos.PaySettlementRequest req, Long operatorId) {
        ProfitSettlement s = require(id);
        if (!ProfitConstants.SETTLE_CONFIRMED.equals(s.getStatus())) {
            throw new ProfitException(ProfitErrorCode.SETTLEMENT_STATE_INVALID,
                    "当前状态 " + s.getStatus() + " 不允许登记付款");
        }
        if (req == null || req.getPaymentRef() == null || req.getPaymentRef().isBlank()) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "paymentRef 不能为空");
        }
        String paymentRef = req.getPaymentRef().trim();
        ProfitSettlement upd = new ProfitSettlement();
        upd.setStatus(ProfitConstants.SETTLE_PAID);
        upd.setPaidAt(LocalDateTime.now());
        upd.setPaymentRef(paymentRef);
        int rows = settlementMapper.update(upd, new LambdaUpdateWrapper<ProfitSettlement>()
                .eq(ProfitSettlement::getId, id)
                .eq(ProfitSettlement::getTenantId, s.getTenantId())
                .eq(ProfitSettlement::getStatus, ProfitConstants.SETTLE_CONFIRMED));
        if (rows == 0) {
            throw new ProfitException(ProfitErrorCode.SETTLEMENT_STATE_INVALID, "状态已变更，请刷新后重试");
        }
        s.setStatus(ProfitConstants.SETTLE_PAID);
        s.setPaidAt(upd.getPaidAt());
        s.setPaymentRef(paymentRef);
        eventBus.publish(ProfitEvent.settlementPaid(s.getTenantId(), s.getId(), s.getSettlementNo(),
                paymentRef, s.getShareTotal()));
        return toVO(s, null);
    }

    @Override
    @Transactional
    public ProfitDtos.SettlementVO cancel(Long id, ProfitDtos.CancelSettlementRequest req, Long operatorId) {
        ProfitSettlement s = require(id);
        if (!ProfitConstants.SETTLE_DRAFT.equals(s.getStatus())
                && !ProfitConstants.SETTLE_CONFIRMED.equals(s.getStatus())) {
            throw new ProfitException(ProfitErrorCode.SETTLEMENT_STATE_INVALID,
                    "当前状态 " + s.getStatus() + " 不允许取消");
        }
        if (req == null || req.getReason() == null || req.getReason().isBlank()) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "取消原因不能为空");
        }
        String reason = req.getReason().trim();
        String from = s.getStatus();
        ProfitSettlement upd = new ProfitSettlement();
        upd.setStatus(ProfitConstants.SETTLE_CANCELLED);
        upd.setCancelReason(reason);
        int rows = settlementMapper.update(upd, new LambdaUpdateWrapper<ProfitSettlement>()
                .eq(ProfitSettlement::getId, id)
                .eq(ProfitSettlement::getTenantId, s.getTenantId())
                .eq(ProfitSettlement::getStatus, from));
        if (rows == 0) {
            throw new ProfitException(ProfitErrorCode.SETTLEMENT_STATE_INVALID, "状态已变更，请刷新后重试");
        }
        // 释放明细：逻辑删行（deleted=0 查询自动排除，可重结算）
        lineMapper.delete(new LambdaQueryWrapper<ProfitSettlementLine>()
                .eq(ProfitSettlementLine::getSettlementId, id));
        s.setStatus(ProfitConstants.SETTLE_CANCELLED);
        s.setCancelReason(reason);
        eventBus.publish(ProfitEvent.settlementCancelled(s.getTenantId(), s.getId(), s.getSettlementNo(),
                reason, operatorId));
        return toVO(s, null);
    }

    // ------------------------------------------------------------------ helpers

    private ProfitSettlement require(Long id) {
        ProfitSettlement s = settlementMapper.selectById(id);
        if (s == null || !Objects.equals(s.getTenantId(), TenantContext.require())) {
            throw new ProfitException(ProfitErrorCode.SETTLEMENT_NOT_FOUND, "id=" + id);
        }
        return s;
    }

    private ProfitDtos.SettlementVO toVO(ProfitSettlement s, List<ProfitSettlementLine> lines) {
        ProfitDtos.SettlementVO vo = new ProfitDtos.SettlementVO();
        vo.setId(s.getId());
        vo.setSettlementNo(s.getSettlementNo());
        vo.setPartnerType(s.getPartnerType());
        vo.setPartnerId(s.getPartnerId());
        vo.setSnapshotCount(s.getSnapshotCount());
        vo.setShareTotal(s.getShareTotal());
        vo.setCurrencyCode(s.getCurrencyCode());
        vo.setStatus(s.getStatus());
        vo.setConfirmedAt(s.getConfirmedAt());
        vo.setConfirmedBy(s.getConfirmedBy());
        vo.setPaidAt(s.getPaidAt());
        vo.setPaymentRef(s.getPaymentRef());
        vo.setCancelReason(s.getCancelReason());
        vo.setRemark(s.getRemark());
        vo.setCreatedBy(s.getCreatedBy());
        vo.setCreatedAt(s.getCreatedAt());
        vo.setUpdatedAt(s.getUpdatedAt());
        if (lines != null) {
            vo.setLines(lines.stream().map(this::toLineVO).toList());
        }
        return vo;
    }

    private ProfitDtos.SettlementLineVO toLineVO(ProfitSettlementLine line) {
        ProfitDtos.SettlementLineVO vo = new ProfitDtos.SettlementLineVO();
        vo.setId(line.getId());
        vo.setShareItemId(line.getShareItemId());
        vo.setSnapshotId(line.getSnapshotId());
        vo.setOrderId(line.getOrderId());
        vo.setSnapshotNo(line.getSnapshotNo());
        vo.setRuleId(line.getRuleId());
        vo.setPartnerType(line.getPartnerType());
        vo.setPartnerId(line.getPartnerId());
        vo.setShareBase(line.getShareBase());
        vo.setShareRate(line.getShareRate());
        vo.setShareAmount(line.getShareAmount());
        vo.setCurrencyCode(line.getCurrencyCode());
        return vo;
    }
}
