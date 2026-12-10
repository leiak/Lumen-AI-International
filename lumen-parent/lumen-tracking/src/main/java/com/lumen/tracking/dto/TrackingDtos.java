package com.lumen.tracking.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 跟踪与异常域请求/视图 DTO. */
public final class TrackingDtos {
    private TrackingDtos() {}

    public record IngestRequest(
            String requestId,
            String sourceType,
            String sourceEventId,
            Long orderId,
            Long bookingId,
            String containerNo,
            String rawType,
            LocalDateTime eventTime,
            String description,
            String payloadJson
    ) {}

    public record EventView(
            Long id,
            String eventNo,
            Long orderId,
            String businessKey,
            String rawType,
            String eventType,
            LocalDateTime eventTime,
            String pipelineStatus,
            String mileCode,
            String description
    ) {}

    public record MilestoneView(
            String mileCode,
            LocalDateTime reachedAt,
            String status
    ) {}

    public record TimelineView(
            Long orderId,
            List<EventView> events,
            List<MilestoneView> milestones
    ) {}

    public record EtaRequest(
            String relatedBizType,
            Long relatedBizId,
            String targetEvent,
            LocalDateTime predictedAt,
            BigDecimal confidence,
            String sourceModel
    ) {}

    public record EtaView(
            Long id,
            String relatedBizType,
            Long relatedBizId,
            String targetEvent,
            LocalDateTime predictedAt,
            BigDecimal confidence,
            String status,
            LocalDateTime confirmedAt
    ) {}

    public record ExceptionCreateRequest(
            Long orderId,
            Long trackingEventId,
            String exceptionType,
            String severity,
            String description,
            LocalDateTime occurredAt,
            String responsibleParty
    ) {}

    public record ExceptionView(
            Long id,
            String exceptionNo,
            Long orderId,
            String exceptionType,
            String severity,
            String status,
            Integer escalatedLevel,
            LocalDateTime slaFirstResponseAt,
            LocalDateTime firstRespondedAt,
            LocalDateTime slaResolveAt,
            LocalDateTime resolvedAt,
            LocalDateTime closedAt
    ) {}
}
