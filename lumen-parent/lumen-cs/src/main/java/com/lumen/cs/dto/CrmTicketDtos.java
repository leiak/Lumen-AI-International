package com.lumen.cs.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;

/** CRM 服务工单 DTO（Iteration 4.61）. */
public final class CrmTicketDtos {
    private CrmTicketDtos() {}

    public record CreateRequest(
            @NotBlank(message = "title 不能为空") @Size(max = 200) String title,
            @Size(max = 2000) String description,
            String ticketType,
            String source,
            String priority,
            Long customerId,
            Long orderId,
            Long exceptionId
    ) {}

    public record AssignRequest(
            @NotNull(message = "assigneeId 不能为空") Long assigneeId
    ) {}

    public record ResolveRequest(
            @NotBlank(message = "resolution 不能为空") @Size(max = 1000) String resolution
    ) {}

    public record CancelRequest(
            @NotBlank(message = "reason 不能为空") @Size(max = 500) String reason
    ) {}

    public record EscalateRequest(
            @NotBlank(message = "reason 不能为空") @Size(max = 500) String reason
    ) {}

    public record RateRequest(
            @NotNull(message = "rating 不能为空") @Min(1) @Max(5) Integer rating,
            @Size(max = 500) String comment
    ) {}

    public record CommentRequest(
            @NotBlank(message = "content 不能为空") @Size(max = 1000) String content
    ) {}

    public record LogView(
            Long id,
            String action,
            String fromStatus,
            String toStatus,
            Long operatorId,
            String operatorName,
            String content,
            LocalDateTime createdAt
    ) {}

    public record View(
            Long id,
            String ticketNo,
            String title,
            String description,
            String ticketType,
            String source,
            String priority,
            String status,
            Long customerId,
            Long orderId,
            Long exceptionId,
            Long assigneeId,
            String assigneeName,
            Boolean escalated,
            Integer escalationLevel,
            String resolution,
            Integer satisfactionRating,
            String satisfactionComment,
            LocalDateTime ratedAt,
            LocalDateTime assignedAt,
            LocalDateTime startedAt,
            LocalDateTime resolvedAt,
            LocalDateTime closedAt,
            LocalDateTime cancelledAt,
            String cancelReason,
            Long createdBy,
            String createdByName,
            LocalDateTime slaResponseDeadline,
            LocalDateTime slaResolveDeadline,
            Boolean slaResponseBreached,
            Boolean slaResolveBreached,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            List<LogView> logs
    ) {}

    public record AssigneeView(
            Long id,
            String username,
            String displayName
    ) {}
}
