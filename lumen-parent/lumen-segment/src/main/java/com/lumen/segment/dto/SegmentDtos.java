package com.lumen.segment.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 多式联运段域请求/视图 DTO. */
public final class SegmentDtos {
    private SegmentDtos() {}

    public record CreateRequest(
            Long orderId,
            Integer segmentNo,
            String segmentMode,
            Long originId,
            Long destId,
            Long carrierId,
            LocalDate etd,
            LocalDate eta,
            String requestId,
            String remark
    ) {}

    public record AdvanceRequest(
            String action,
            String reason,
            String requestId
    ) {}

    public record HandoverRequest(
            Long orderId,
            Long fromSegmentId,
            Long toSegmentId,
            String handoverType,
            LocalDateTime eventTime,
            String location,
            BigDecimal quantity,
            String docNo,
            Integer exceptionFlag,
            String responsibilityParty,
            String requestId,
            String remark
    ) {}

    public record View(
            Long id,
            String segmentNoLabel,
            Long orderId,
            Integer segmentNo,
            String segmentMode,
            Long originId,
            Long destId,
            Long carrierId,
            LocalDate etd,
            LocalDate eta,
            String segmentStatus,
            Long handoverEventId,
            String requestId,
            String remark
    ) {}

    public record HandoverView(
            Long id,
            Long orderId,
            Long fromSegmentId,
            Long toSegmentId,
            String handoverType,
            LocalDateTime eventTime,
            String location,
            BigDecimal quantity,
            String docNo,
            Integer exceptionFlag,
            String responsibilityParty,
            String requestId,
            String remark
    ) {}

    /** 段合并后的整体联运状态（只读派生，不写 t_order）. */
    public record OverallView(
            Long orderId,
            String overallStatus,
            Integer totalSegments,
            Integer deliveredSegments,
            Integer exceptionSegments,
            List<View> segments
    ) {}

    /** 交接异常跨段回溯责任链. */
    public record TraceView(
            Long handoverId,
            Long orderId,
            Long fromSegmentId,
            Long toSegmentId,
            String responsibilityParty,
            List<String> chain
    ) {}

    public record GatewayAck(
            String externalRef,
            Boolean accepted,
            String message
    ) {}
}
