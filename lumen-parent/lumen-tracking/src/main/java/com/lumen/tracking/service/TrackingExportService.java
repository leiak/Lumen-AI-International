package com.lumen.tracking.service;

import com.lumen.common.export.ExportSupport;
import com.lumen.tracking.TrackingErrorCode;
import com.lumen.tracking.TrackingException;
import com.lumen.tracking.dto.TrackingDtos;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 跟踪导出服务（4.34）：两个只读导出方法，共用 {@link ExportSupport} 与 format 校验口径。
 *
 * <ul>
 *   <li>{@link #exportEvents}：跟踪事件 11 列，复用 {@link TrackingIngestService#list}；</li>
 *   <li>{@link #exportExceptions}：异常单 18 列，复用 {@link ExceptionService#list}。</li>
 * </ul>
 *
 * <p>format 先校验再取数，非法抛 {@link TrackingErrorCode#PARAM_INVALID}；列用 {@link Arrays#asList} 容忍空值。
 */
@Service
@RequiredArgsConstructor
public class TrackingExportService {
    private static final List<String> EVENT_HEADERS = List.of(
            "ID", "事件号", "委托单 ID", "业务键", "原始类型", "规范类型",
            "事件时间", "管道状态", "里程碑", "描述", "丢弃原因"
    );
    private static final List<String> EXCEPTION_HEADERS = List.of(
            "ID", "异常号", "委托单 ID", "异常类型", "等级", "状态", "升级层级",
            "首次响应时限", "首次响应时间", "解决时限", "已解决时间", "已关闭时间",
            "描述", "责任方", "根因", "解决方案", "处理人", "重开时间"
    );

    private final TrackingIngestService eventDelegate;
    private final ExceptionService exceptionDelegate;

    public byte[] exportEvents(Long tenantId, Long orderId, String pipelineStatus, String format) {
        String fmt = normalizeFormat(format);
        List<TrackingDtos.EventView> rows = eventDelegate.list(tenantId, orderId, pipelineStatus);
        List<List<Object>> table = new ArrayList<>(rows.size());
        for (TrackingDtos.EventView v : rows) {
            table.add(Arrays.asList(
                    v.id(), v.eventNo(), v.orderId(), v.businessKey(), v.rawType(), v.eventType(),
                    v.eventTime(), v.pipelineStatus(), v.mileCode(), v.description(),
                    v.discardedReason()
            ));
        }
        return "pdf".equals(fmt)
                ? ExportSupport.pdf("跟踪事件导出", EVENT_HEADERS, table)
                : ExportSupport.xlsx("跟踪事件", EVENT_HEADERS, table);
    }

    public byte[] exportExceptions(Long tenantId, String status, String severity, String format) {
        String fmt = normalizeFormat(format);
        List<TrackingDtos.ExceptionView> rows = exceptionDelegate.list(tenantId, status, severity);
        List<List<Object>> table = new ArrayList<>(rows.size());
        for (TrackingDtos.ExceptionView v : rows) {
            table.add(Arrays.asList(
                    v.id(), v.exceptionNo(), v.orderId(), v.exceptionType(), v.severity(),
                    v.status(), v.escalatedLevel(), v.slaFirstResponseAt(), v.firstRespondedAt(),
                    v.slaResolveAt(), v.resolvedAt(), v.closedAt(), v.description(),
                    v.responsibleParty(), v.rootCause(), v.solution(), v.assignee(), v.reopenedAt()
            ));
        }
        return "pdf".equals(fmt)
                ? ExportSupport.pdf("异常单导出", EXCEPTION_HEADERS, table)
                : ExportSupport.xlsx("异常单", EXCEPTION_HEADERS, table);
    }

    private static String normalizeFormat(String format) {
        String fmt = format == null || format.isBlank() ? "xlsx" : format.trim().toLowerCase();
        if (!"xlsx".equals(fmt) && !"pdf".equals(fmt)) {
            throw new TrackingException(TrackingErrorCode.PARAM_INVALID,
                    "不支持的导出格式: " + format);
        }
        return fmt;
    }
}
