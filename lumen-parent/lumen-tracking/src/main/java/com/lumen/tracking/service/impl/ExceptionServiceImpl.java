package com.lumen.tracking.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.tracking.TrackingErrorCode;
import com.lumen.tracking.TrackingException;
import com.lumen.tracking.dto.TrackingDtos;
import com.lumen.tracking.entity.ExceptionEvent;
import com.lumen.tracking.entity.TrackingEvent;
import com.lumen.tracking.mapper.ExceptionEventMapper;
import com.lumen.tracking.mapper.TrackingEventMapper;
import com.lumen.tracking.service.ExceptionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 异常事件响应实现；状态常量与 V49 EXCEPTION seed 逐字一致. */
@Service
@RequiredArgsConstructor
public class ExceptionServiceImpl implements ExceptionService {

    public static final String SM_EXCEPTION = "EXCEPTION";
    public static final String PENDING = "PENDING";
    public static final String PROCESSING = "PROCESSING";
    public static final String ESCALATED = "ESCALATED";
    public static final String TICKETED = "TICKETED";
    public static final String RESOLVED = "RESOLVED";
    public static final String CLOSED = "CLOSED";
    public static final String REOPENED = "REOPENED";

    private static final Map<String, Duration[]> SLA = Map.of(
            "HIGH", new Duration[]{Duration.ofMinutes(15), Duration.ofHours(4)},
            "MEDIUM", new Duration[]{Duration.ofHours(1), Duration.ofHours(24)},
            "LOW", new Duration[]{Duration.ofHours(4), Duration.ofHours(72)});

    private static final Set<String> EXCEPTION_EVENTS =
            Set.of("DELAY", "DAMAGE", "DETAINED", "INSPECTION", "DANGEROUS", "EXCEPTION");

    private final ExceptionEventMapper mapper;
    private final TrackingEventMapper trackingMapper;
    private final NumberGenerator numberGenerator;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;

    @Override
    @Transactional
    public TrackingDtos.ExceptionView create(Long tenantId, TrackingDtos.ExceptionCreateRequest req) {
        if (tenantId == null || req == null || req.exceptionType() == null || req.severity() == null) {
            throw new TrackingException(TrackingErrorCode.PARAM_INVALID, "异常类型/等级不能为空");
        }
        return insert(tenantId, req.orderId(), req.trackingEventId(), req.exceptionType(),
                req.severity(), req.description(), req.occurredAt(), req.responsibleParty());
    }

    @Override
    @Transactional
    public TrackingDtos.ExceptionView createFromEvent(Long tenantId, TrackingEvent event, String standard) {
        String type = standard == null ? "" : standard.toUpperCase(Locale.ROOT);
        if (!EXCEPTION_EVENTS.contains(type)) {
            return null;
        }
        String severity = switch (type) {
            case "DAMAGE", "DETAINED", "DANGEROUS" -> "HIGH";
            case "DELAY", "INSPECTION" -> "MEDIUM";
            default -> "LOW";
        };
        TrackingDtos.ExceptionView view = insert(tenantId, event.getOrderId(), event.getId(),
                type, severity, event.getDescription(), event.getEventTime(), null);

        stateMachineEngine.assertTransition("TRACKING", "PUBLISHED", "ANOMALOUS");
        trackingMapper.update(null, new LambdaUpdateWrapper<TrackingEvent>()
                .eq(TrackingEvent::getId, event.getId())
                .eq(TrackingEvent::getPipelineStatus, "PUBLISHED")
                .set(TrackingEvent::getPipelineStatus, "ANOMALOUS")
                .set(TrackingEvent::getExceptionEventId, view.id()));
        return view;
    }

    @Override
    @Transactional
    public TrackingDtos.ExceptionView assign(Long tenantId, Long id, Long assignee) {
        ExceptionEvent row = require(tenantId, id);
        String from = row.getStatus();
        transition(row, from, PROCESSING);
        row.setAssignee(assignee);
        row.setFirstRespondedAt(LocalDateTime.now());
        update(row, from);
        publish(row, com.lumen.tracking.event.TrackingEvent.EXCEPTION_ASSIGNED, "assigned");
        return toView(row);
    }

    @Override
    @Transactional
    public TrackingDtos.ExceptionView escalate(Long tenantId, Long id, String reason) {
        ExceptionEvent row = require(tenantId, id);
        if (!PROCESSING.equals(row.getStatus()) && !ESCALATED.equals(row.getStatus())) {
            throw new TrackingException(TrackingErrorCode.STATE_TRANSITION_INVALID,
                    "只有 PROCESSING/ESCALATED 可升级");
        }
        String from = row.getStatus();
        transition(row, from, ESCALATED);
        row.setEscalatedLevel((row.getEscalatedLevel() == null ? 0 : row.getEscalatedLevel()) + 1);
        update(row, from);
        publish(row, com.lumen.tracking.event.TrackingEvent.EXCEPTION_ESCALATED, reason);
        return toView(row);
    }

    @Override
    @Transactional
    public TrackingDtos.ExceptionView ticket(Long tenantId, Long id, String ticketNo) {
        ExceptionEvent row = require(tenantId, id);
        if (!PROCESSING.equals(row.getStatus()) && !ESCALATED.equals(row.getStatus())) {
            throw new TrackingException(TrackingErrorCode.STATE_TRANSITION_INVALID,
                    "只有 PROCESSING/ESCALATED 可转工单");
        }
        String from = row.getStatus();
        transition(row, from, TICKETED);
        row.setSolution(ticketNo);
        update(row, from);
        publish(row, com.lumen.tracking.event.TrackingEvent.EXCEPTION_TICKETED, ticketNo);
        return toView(row);
    }

    @Override
    @Transactional
    public TrackingDtos.ExceptionView resolve(Long tenantId, Long id, String solution) {
        ExceptionEvent row = require(tenantId, id);
        if (!PROCESSING.equals(row.getStatus()) && !ESCALATED.equals(row.getStatus())) {
            throw new TrackingException(TrackingErrorCode.STATE_TRANSITION_INVALID,
                    "只有 PROCESSING/ESCALATED 可解决");
        }
        String from = row.getStatus();
        transition(row, from, RESOLVED);
        row.setSolution(solution);
        row.setResolvedAt(LocalDateTime.now());
        update(row, from);
        publish(row, com.lumen.tracking.event.TrackingEvent.EXCEPTION_RESOLVED, solution);
        return toView(row);
    }

    @Override
    @Transactional
    public TrackingDtos.ExceptionView close(Long tenantId, Long id) {
        ExceptionEvent row = require(tenantId, id);
        if (!RESOLVED.equals(row.getStatus())) {
            throw new TrackingException(TrackingErrorCode.STATE_TRANSITION_INVALID, "只有 RESOLVED 可关闭");
        }
        transition(row, RESOLVED, CLOSED);
        row.setClosedAt(LocalDateTime.now());
        update(row, "RESOLVED");
        publish(row, com.lumen.tracking.event.TrackingEvent.EXCEPTION_CLOSED, "closed");
        return toView(row);
    }

    @Override
    @Transactional
    public TrackingDtos.ExceptionView reopen(Long tenantId, Long id, String reason) {
        ExceptionEvent row = require(tenantId, id);
        if (!CLOSED.equals(row.getStatus())) {
            throw new TrackingException(TrackingErrorCode.ALREADY_CLOSED, "只有 CLOSED 可重开");
        }
        transition(row, CLOSED, REOPENED);
        row.setReopenedAt(LocalDateTime.now());
        row.setEscalatedLevel(0);
        update(row, "CLOSED");
        publish(row, com.lumen.tracking.event.TrackingEvent.EXCEPTION_REOPENED, reason);
        return toView(row);
    }

    @Override
    public TrackingDtos.ExceptionView get(Long tenantId, Long id) {
        return toView(require(tenantId, id));
    }

    @Override
    public java.util.List<TrackingDtos.ExceptionView> list(Long tenantId, String status, String severity) {
        String st = status == null || status.isBlank() ? null : status.trim();
        String sv = severity == null || severity.isBlank() ? null : severity.trim();
        return mapper.selectList(new LambdaQueryWrapper<ExceptionEvent>()
                        .eq(ExceptionEvent::getTenantId, tenantId)
                        .eq(st != null, ExceptionEvent::getStatus, st)
                        .eq(sv != null, ExceptionEvent::getSeverity, sv)
                        .orderByDesc(ExceptionEvent::getId))
                .stream().map(ExceptionServiceImpl::toView).toList();
    }

    private TrackingDtos.ExceptionView insert(Long tenantId, Long orderId, Long trackingEventId,
                                              String type, String severity, String description,
                                              LocalDateTime occurredAt, String responsibleParty) {
        Duration[] sla = SLA.get(severity);
        if (sla == null) {
            throw new TrackingException(TrackingErrorCode.EXCEPTION_SEVERITY_INVALID);
        }
        LocalDateTime base = occurredAt == null ? LocalDateTime.now() : occurredAt;
        ExceptionEvent row = new ExceptionEvent();
        row.setTenantId(tenantId);
        row.setExceptionNo(numberGenerator.generate("EXC"));
        row.setOrderId(orderId);
        row.setTrackingEventId(trackingEventId);
        row.setExceptionType(type);
        row.setSeverity(severity);
        row.setDescription(description);
        row.setResponsibleParty(responsibleParty);
        row.setCustomerNotified(false);
        row.setStatus(PENDING);
        row.setEscalatedLevel(0);
        row.setSlaFirstResponseAt(base.plus(sla[0]));
        row.setSlaResolveAt(base.plus(sla[1]));
        mapper.insert(row);
        publish(row, com.lumen.tracking.event.TrackingEvent.EXCEPTION_CREATED, type);
        return toView(row);
    }

    private void transition(ExceptionEvent row, String from, String to) {
        stateMachineEngine.assertTransition(SM_EXCEPTION, from, to);
        row.setStatus(to);
    }

    private void update(ExceptionEvent row, String from) {
        LambdaUpdateWrapper<ExceptionEvent> wrapper = new LambdaUpdateWrapper<ExceptionEvent>()
                .eq(ExceptionEvent::getId, row.getId())
                .eq(ExceptionEvent::getStatus, from)
                .set(ExceptionEvent::getStatus, row.getStatus());
        wrapper.set(ExceptionEvent::getAssignee, row.getAssignee())
                .set(ExceptionEvent::getFirstRespondedAt, row.getFirstRespondedAt())
                .set(ExceptionEvent::getEscalatedLevel, row.getEscalatedLevel())
                .set(ExceptionEvent::getSolution, row.getSolution())
                .set(ExceptionEvent::getResolvedAt, row.getResolvedAt())
                .set(ExceptionEvent::getClosedAt, row.getClosedAt())
                .set(ExceptionEvent::getReopenedAt, row.getReopenedAt());
        if (mapper.update(null, wrapper) == 0) {
            throw new TrackingException(TrackingErrorCode.STATE_TRANSITION_INVALID, "异常 CAS 未命中");
        }
    }

    private void publish(ExceptionEvent row, String eventType, String reason) {
        eventBus.publish(com.lumen.tracking.event.TrackingEvent.of(
                eventType, row.getTenantId(), row.getId(), row.getOrderId(), null, reason));
    }

    private ExceptionEvent require(Long tenantId, Long exceptionId) {
        ExceptionEvent row = mapper.selectOne(new LambdaQueryWrapper<ExceptionEvent>()
                .eq(ExceptionEvent::getTenantId, tenantId)
                .eq(ExceptionEvent::getId, exceptionId));
        if (row == null) throw new TrackingException(TrackingErrorCode.NOT_FOUND);
        return row;
    }

    private static TrackingDtos.ExceptionView toView(ExceptionEvent row) {
        return new TrackingDtos.ExceptionView(row.getId(), row.getExceptionNo(), row.getOrderId(),
                row.getExceptionType(), row.getSeverity(), row.getStatus(), row.getEscalatedLevel(),
                row.getSlaFirstResponseAt(), row.getFirstRespondedAt(), row.getSlaResolveAt(),
                row.getResolvedAt(), row.getClosedAt(),
                row.getDescription(), row.getResponsibleParty(), row.getRootCause(),
                row.getSolution(), row.getAssignee(), row.getReopenedAt());
    }
}
