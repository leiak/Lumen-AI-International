package com.lumen.handling.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 装卸与换装转运域请求/视图 DTO. */
public final class HandlingDtos {
    private HandlingDtos() {}

    public record CreateTaskRequest(
            Long orderId,
            Long fromSegmentId,
            Long toSegmentId,
            Long transitHubId,
            String tsMode,
            LocalDateTime plannedAt,
            String requestId,
            String remark
    ) {}

    public record AdvanceRequest(
            String action,
            String reason,
            String requestId
    ) {}

    public record CreateOrderRequest(
            Long transshipmentTaskId,
            String workType,
            Long resourceId,
            Long handlerId,
            String remark
    ) {}

    public record OccupyRequest(
            Long resourceId,
            String occupiedBy,
            String requestId
    ) {}

    public record TaskView(
            Long id,
            String taskNo,
            Long orderId,
            Long fromSegmentId,
            Long toSegmentId,
            Long transitHubId,
            String tsMode,
            String tsStatus,
            Long resourceId,
            LocalDateTime plannedAt,
            LocalDateTime actualAt,
            String requestId,
            String remark
    ) {}

    public record OrderView(
            Long id,
            String handlingNo,
            Long transshipmentTaskId,
            String workType,
            Long resourceId,
            Long handlerId,
            String hdStatus,
            LocalDateTime startedAt,
            LocalDateTime completedAt,
            String remark
    ) {}

    public record ResourceView(
            Long id,
            String resourceNo,
            String resourceType,
            BigDecimal capacity,
            Long transitHubId,
            String resStatus,
            String occupiedBy,
            String remark
    ) {}

    public record HubView(
            Long id,
            String hubNo,
            String hubName,
            String hubType,
            String country,
            String region,
            String address,
            BigDecimal capacity,
            String hubStatus
    ) {}

    /** 4.42 枢纽新建/更新；hubNo 仅 create 使用，update 忽略（编号不可改）。 */
    public record HubUpsertRequest(
            String hubNo,
            String hubName,
            String hubType,
            String country,
            String region,
            String address,
            BigDecimal capacity,
            String hubStatus
    ) {}

    /** 4.42 资源新建/更新；状态与占用方仍由 occupy/release 原子维护，不入参。 */
    public record ResourceUpsertRequest(
            String resourceNo,
            String resourceType,
            BigDecimal capacity,
            Long transitHubId,
            String remark
    ) {}

    /** 直装/暂存策略判定结果. */
    public record LoadStrategyView(
            Long taskId,
            String strategy,
            String reason
    ) {}
}
