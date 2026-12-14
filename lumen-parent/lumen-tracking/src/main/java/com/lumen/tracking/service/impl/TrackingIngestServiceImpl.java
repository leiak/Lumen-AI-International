package com.lumen.tracking.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.tracking.TrackingErrorCode;
import com.lumen.tracking.TrackingException;
import com.lumen.tracking.dto.TrackingDtos;
import com.lumen.tracking.entity.TrackingEvent;
import com.lumen.tracking.mapper.TrackingEventMapper;
import com.lumen.tracking.service.ExceptionService;
import com.lumen.tracking.service.MilestoneService;
import com.lumen.tracking.service.NormalizationHook;
import com.lumen.tracking.service.TrackingIngestService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** EP-5 入站管道实现：幂等、清洗、合并、发布/丢弃. */
@Service
@RequiredArgsConstructor
public class TrackingIngestServiceImpl implements TrackingIngestService {

    public static final String SM_TRACKING = "TRACKING";
    public static final String RAW = "RAW";
    public static final String NORMALIZED = "NORMALIZED";
    public static final String PUBLISHED = "PUBLISHED";
    public static final String DISCARDED = "DISCARDED";

    private static final long MERGE_TOLERANCE_MINUTES = 30;

    private final TrackingEventMapper mapper;
    private final NumberGenerator numberGenerator;
    private final NormalizationHook normalizationHook;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;
    private final MilestoneService milestoneService;
    private final ExceptionService exceptionService;

    @Override
    @Transactional
    public TrackingDtos.EventView ingest(Long tenantId, TrackingDtos.IngestRequest req) {
        if (tenantId == null || req == null || req.requestId() == null || req.requestId().isBlank()
                || req.rawType() == null || req.rawType().isBlank() || req.eventTime() == null) {
            throw new TrackingException(TrackingErrorCode.PARAM_INVALID, "租户/幂等键/原始事件/事件时间不能为空");
        }

        TrackingEvent existing = mapper.selectOne(new LambdaQueryWrapper<TrackingEvent>()
                .eq(TrackingEvent::getTenantId, tenantId)
                .eq(TrackingEvent::getRequestId, req.requestId()));
        if (existing != null) {
            return toView(existing);
        }

        String businessKey = (req.orderId() == null ? "NONE" : req.orderId()) + "|"
                + req.rawType().trim().toUpperCase(Locale.ROOT);

        TrackingEvent row = new TrackingEvent();
        row.setTenantId(tenantId);
        row.setEventNo(numberGenerator.generate("TRK"));
        row.setRequestId(req.requestId());
        row.setSourceType(req.sourceType() == null ? "MANUAL" : req.sourceType());
        row.setSourceEventId(req.sourceEventId());
        row.setOrderId(req.orderId());
        row.setBookingId(req.bookingId());
        row.setContainerNo(req.containerNo());
        row.setBusinessKey(businessKey);
        row.setRawType(req.rawType());
        row.setEventTime(req.eventTime());
        row.setDescription(req.description());
        row.setPayloadJson(req.payloadJson());
        row.setPipelineStatus(RAW);
        mapper.insert(row);

        transition(row, RAW, NORMALIZED);
        String standard = normalizationHook.normalize(req.rawType());
        boolean duplicate = hasRecentDuplicate(tenantId, businessKey, req.eventTime());
        row.setEventType(standard);
        row.setNormalizedAt(LocalDateTime.now());
        requireUpdated(mapper.update(null, new LambdaUpdateWrapper<TrackingEvent>()
                .eq(TrackingEvent::getId, row.getId())
                .eq(TrackingEvent::getPipelineStatus, RAW)
                .set(TrackingEvent::getPipelineStatus, NORMALIZED)
                .set(TrackingEvent::getEventType, row.getEventType())
                .set(TrackingEvent::getNormalizedAt, row.getNormalizedAt())));

        if (standard == null || standard.isBlank() || duplicate) {
            String reason = standard == null || standard.isBlank()
                    ? "UNRECOGNIZED_TYPE" : "DUPLICATE_WITHIN_TOLERANCE";
            transition(row, NORMALIZED, DISCARDED);
            row.setDiscardedReason(reason);
            LambdaUpdateWrapper<TrackingEvent> discard = new LambdaUpdateWrapper<TrackingEvent>()
                    .eq(TrackingEvent::getId, row.getId())
                    .eq(TrackingEvent::getPipelineStatus, NORMALIZED)
                    .set(TrackingEvent::getPipelineStatus, DISCARDED)
                    .set(TrackingEvent::getEventType, row.getEventType())
                    .set(TrackingEvent::getNormalizedAt, row.getNormalizedAt())
                    .set(TrackingEvent::getDiscardedReason, reason);
            requireUpdated(mapper.update(null, discard));
            publish(row, com.lumen.tracking.event.TrackingEvent.NORMALIZED, reason);
            publish(row, com.lumen.tracking.event.TrackingEvent.DISCARDED, reason);
            return toView(row);
        }

        transition(row, NORMALIZED, PUBLISHED);
        row.setPublishedAt(LocalDateTime.now());
        LambdaUpdateWrapper<TrackingEvent> publish = new LambdaUpdateWrapper<TrackingEvent>()
                .eq(TrackingEvent::getId, row.getId())
                .eq(TrackingEvent::getPipelineStatus, NORMALIZED)
                .set(TrackingEvent::getPipelineStatus, PUBLISHED)
                .set(TrackingEvent::getEventType, standard)
                .set(TrackingEvent::getNormalizedAt, row.getNormalizedAt())
                .set(TrackingEvent::getPublishedAt, row.getPublishedAt());
        requireUpdated(mapper.update(null, publish));
        publish(row, com.lumen.tracking.event.TrackingEvent.NORMALIZED, standard);
        publish(row, com.lumen.tracking.event.TrackingEvent.PUBLISHED, standard);
        milestoneService.onPublished(tenantId, row);
        exceptionService.createFromEvent(tenantId, row, standard);
        return toView(row);
    }

    @Override
    public TrackingDtos.EventView get(Long tenantId, Long eventId) {
        TrackingEvent row = require(tenantId, eventId);
        return toView(row);
    }

    @Override
    public List<TrackingDtos.EventView> timeline(Long tenantId, Long orderId) {
        return mapper.selectList(new LambdaQueryWrapper<TrackingEvent>()
                        .eq(TrackingEvent::getTenantId, tenantId)
                        .eq(TrackingEvent::getOrderId, orderId)
                        .orderByAsc(TrackingEvent::getEventTime))
                .stream().map(TrackingIngestServiceImpl::toView).toList();
    }

    @Override
    public List<TrackingDtos.EventView> list(Long tenantId, Long orderId, String pipelineStatus) {
        String status = pipelineStatus == null || pipelineStatus.isBlank() ? null : pipelineStatus.trim();
        return mapper.selectList(new LambdaQueryWrapper<TrackingEvent>()
                        .eq(TrackingEvent::getTenantId, tenantId)
                        .eq(orderId != null, TrackingEvent::getOrderId, orderId)
                        .eq(status != null, TrackingEvent::getPipelineStatus, status)
                        .orderByDesc(TrackingEvent::getId))
                .stream().map(TrackingIngestServiceImpl::toView).toList();
    }

    private boolean hasRecentDuplicate(Long tenantId, String businessKey, LocalDateTime eventTime) {
        List<TrackingEvent> rows = mapper.selectList(new LambdaQueryWrapper<TrackingEvent>()
                .eq(TrackingEvent::getTenantId, tenantId)
                .eq(TrackingEvent::getBusinessKey, businessKey)
                .in(TrackingEvent::getPipelineStatus, List.of(NORMALIZED, PUBLISHED))
                .between(TrackingEvent::getEventTime,
                        eventTime.minusMinutes(MERGE_TOLERANCE_MINUTES),
                        eventTime.plusMinutes(MERGE_TOLERANCE_MINUTES)));
        return !rows.isEmpty();
    }

    private void transition(TrackingEvent row, String from, String to) {
        stateMachineEngine.assertTransition(SM_TRACKING, from, to);
        row.setPipelineStatus(to);
    }

    private void publish(TrackingEvent row, String eventType, String reason) {
        eventBus.publish(com.lumen.tracking.event.TrackingEvent.of(
                eventType, row.getTenantId(), row.getId(), row.getOrderId(), row.getMileCode(), reason));
    }

    private static void requireUpdated(int n) {
        if (n == 0) {
            throw new TrackingException(TrackingErrorCode.STATE_TRANSITION_INVALID, "状态 CAS 更新未命中");
        }
    }

    private TrackingEvent require(Long tenantId, Long eventId) {
        TrackingEvent row = mapper.selectOne(new LambdaQueryWrapper<TrackingEvent>()
                .eq(TrackingEvent::getTenantId, tenantId)
                .eq(TrackingEvent::getId, eventId));
        if (row == null) throw new TrackingException(TrackingErrorCode.NOT_FOUND);
        return row;
    }

    private static TrackingDtos.EventView toView(TrackingEvent row) {
        return new TrackingDtos.EventView(row.getId(), row.getEventNo(), row.getOrderId(),
                row.getBusinessKey(), row.getRawType(), row.getEventType(), row.getEventTime(),
                row.getPipelineStatus(), row.getMileCode(), row.getDescription(),
                row.getDiscardedReason());
    }
}
