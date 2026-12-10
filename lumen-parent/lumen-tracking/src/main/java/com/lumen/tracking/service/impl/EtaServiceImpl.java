package com.lumen.tracking.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.tracking.TrackingErrorCode;
import com.lumen.tracking.TrackingException;
import com.lumen.tracking.dto.TrackingDtos;
import com.lumen.tracking.entity.Eta;
import com.lumen.tracking.event.TrackingEvent;
import com.lumen.tracking.mapper.EtaMapper;
import com.lumen.tracking.service.EtaService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/** ETA 生命周期实现；状态常量与 V49 的 ETA seed 逐字一致. */
@Service
@RequiredArgsConstructor
public class EtaServiceImpl implements EtaService {

    public static final String SM_ETA = "ETA";
    public static final String INITIAL = "INITIAL";
    public static final String GENERATED = "GENERATED";
    public static final String REFRESHED = "REFRESHED";
    public static final String STALE = "STALE";
    public static final String CONFIRMED = "CONFIRMED";

    private static final long CHANGE_THRESHOLD_MINUTES = 120;
    private static final long STALE_HOURS = 36;

    private final EtaMapper mapper;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;

    @Override
    @Transactional
    public TrackingDtos.EtaView generate(Long tenantId, TrackingDtos.EtaRequest req) {
        validate(req);
        Eta existing = findByTarget(tenantId, req);
        if (existing != null) {
            return toView(existing);
        }

        Eta row = new Eta();
        row.setTenantId(tenantId);
        row.setRelatedBizType(req.relatedBizType());
        row.setRelatedBizId(req.relatedBizId());
        row.setTargetEvent(req.targetEvent());
        row.setPredictedAt(req.predictedAt());
        row.setConfidence(req.confidence());
        row.setSourceModel(req.sourceModel());
        row.setStatus(INITIAL);
        mapper.insert(row);

        transition(row, INITIAL, GENERATED);
        requireUpdated(mapper.update(null, new LambdaUpdateWrapper<Eta>()
                .eq(Eta::getId, row.getId())
                .eq(Eta::getStatus, INITIAL)
                .set(Eta::getStatus, GENERATED)
                .set(Eta::getPredictedAt, row.getPredictedAt())));
        publish(row, TrackingEvent.ETA_GENERATED);
        return toView(row);
    }

    @Override
    @Transactional
    public TrackingDtos.EtaView refresh(Long tenantId, TrackingDtos.EtaRequest req) {
        validate(req);
        Eta row = findByTarget(tenantId, req);
        if (row == null) throw new TrackingException(TrackingErrorCode.NOT_FOUND);
        if (!GENERATED.equals(row.getStatus()) && !REFRESHED.equals(row.getStatus())) {
            throw new TrackingException(TrackingErrorCode.STATE_TRANSITION_INVALID,
                    "只有 GENERATED/REFRESHED 可刷新");
        }

        long diffMinutes = Math.abs(Duration.between(row.getPredictedAt(), req.predictedAt()).toMinutes());
        if (diffMinutes <= CHANGE_THRESHOLD_MINUTES) {
            return toView(row);
        }

        String from = row.getStatus();
        transition(row, from, REFRESHED);
        row.setPreviousPredictedAt(row.getPredictedAt());
        row.setPredictedAt(req.predictedAt());
        row.setConfidence(req.confidence());
        requireUpdated(mapper.update(null, new LambdaUpdateWrapper<Eta>()
                .eq(Eta::getId, row.getId())
                .eq(Eta::getStatus, from)
                .set(Eta::getStatus, REFRESHED)
                .set(Eta::getPredictedAt, row.getPredictedAt())
                .set(Eta::getPreviousPredictedAt, row.getPreviousPredictedAt())
                .set(Eta::getConfidence, row.getConfidence())));
        publish(row, TrackingEvent.ETA_UPDATED);
        return toView(row);
    }

    @Override
    @Transactional
    public TrackingDtos.EtaView confirm(Long tenantId, Long etaId) {
        Eta row = mapper.selectOne(new LambdaQueryWrapper<Eta>()
                .eq(Eta::getTenantId, tenantId).eq(Eta::getId, etaId));
        if (row == null) throw new TrackingException(TrackingErrorCode.NOT_FOUND);
        String from = row.getStatus();
        if (!GENERATED.equals(from) && !REFRESHED.equals(from)) {
            throw new TrackingException(TrackingErrorCode.STATE_TRANSITION_INVALID,
                    "只有 GENERATED/REFRESHED 可确认");
        }
        transition(row, from, CONFIRMED);
        row.setConfirmedAt(LocalDateTime.now());
        requireUpdated(mapper.update(null, new LambdaUpdateWrapper<Eta>()
                .eq(Eta::getId, row.getId())
                .eq(Eta::getStatus, from)
                .set(Eta::getStatus, CONFIRMED)
                .set(Eta::getConfirmedAt, row.getConfirmedAt())));
        publish(row, TrackingEvent.ETA_CONFIRMED);
        return toView(row);
    }

    @Override
    public TrackingDtos.EtaView get(Long tenantId, Long etaId) {
        Eta row = mapper.selectOne(new LambdaQueryWrapper<Eta>()
                .eq(Eta::getTenantId, tenantId).eq(Eta::getId, etaId));
        if (row == null) throw new TrackingException(TrackingErrorCode.NOT_FOUND);
        return toView(row);
    }

    @Override
    @Transactional
    public int scanStale() {
        LocalDateTime deadline = LocalDateTime.now().minusHours(STALE_HOURS);
        List<Eta> candidates = mapper.selectList(new LambdaQueryWrapper<Eta>()
                .in(Eta::getStatus, List.of(GENERATED, REFRESHED))
                .lt(Eta::getPredictedAt, deadline));
        int count = 0;
        for (Eta row : candidates) {
            try {
                String from = row.getStatus();
                stateMachineEngine.assertTransition(SM_ETA, from, STALE);
                row.setStatus(STALE);
                row.setStaleAt(LocalDateTime.now());
                if (mapper.update(null, new LambdaUpdateWrapper<Eta>()
                        .eq(Eta::getId, row.getId())
                        .eq(Eta::getStatus, from)
                        .set(Eta::getStatus, STALE)
                        .set(Eta::getStaleAt, row.getStaleAt())) > 0) {
                    publish(row, TrackingEvent.ETA_STALE);
                    count++;
                }
            } catch (RuntimeException e) {
                // 单行失败不阻断整批；由日志/监控跟进。
            }
        }
        return count;
    }

    private Eta findByTarget(Long tenantId, TrackingDtos.EtaRequest req) {
        return mapper.selectOne(new LambdaQueryWrapper<Eta>()
                .eq(Eta::getTenantId, tenantId)
                .eq(Eta::getRelatedBizType, req.relatedBizType())
                .eq(Eta::getRelatedBizId, req.relatedBizId())
                .eq(Eta::getTargetEvent, req.targetEvent()));
    }

    private static void validate(TrackingDtos.EtaRequest req) {
        if (req == null || req.relatedBizType() == null || req.relatedBizId() == null
                || req.targetEvent() == null || req.predictedAt() == null) {
            throw new TrackingException(TrackingErrorCode.PARAM_INVALID, "ETA 参数不完整");
        }
    }

    private void transition(Eta row, String from, String to) {
        stateMachineEngine.assertTransition(SM_ETA, from, to);
        row.setStatus(to);
    }

    private void publish(Eta row, String eventType) {
        eventBus.publish(TrackingEvent.of(eventType, row.getTenantId(), row.getId(), null,
                null, row.getStatus()));
    }

    private static void requireUpdated(int n) {
        if (n == 0) throw new TrackingException(TrackingErrorCode.STATE_TRANSITION_INVALID, "ETA CAS 未命中");
    }

    private static TrackingDtos.EtaView toView(Eta row) {
        return new TrackingDtos.EtaView(row.getId(), row.getRelatedBizType(), row.getRelatedBizId(),
                row.getTargetEvent(), row.getPredictedAt(), row.getConfidence(),
                row.getStatus(), row.getConfirmedAt());
    }
}
