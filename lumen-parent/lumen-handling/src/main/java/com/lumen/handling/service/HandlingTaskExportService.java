package com.lumen.handling.service;

import com.lumen.common.export.ExportSupport;
import com.lumen.handling.HandlingErrorCode;
import com.lumen.handling.HandlingException;
import com.lumen.handling.dto.HandlingDtos;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 转运任务导出服务（4.32）：按当前筛选取 {@link TransshipmentService#list}，
 * 映射主表 13 列后交给通用 {@link ExportSupport} 生成 xlsx / pdf。
 *
 * <p>对应 admin-web {@code pages/Handling/List.tsx}（转运任务列表，非工单）；
 * 范式与 4.28-4.31 一致：format 先校验再取数，列用 {@link Arrays#asList} 容忍空值。
 */
@Service
@RequiredArgsConstructor
public class HandlingTaskExportService {
    private static final List<String> HEADERS = List.of(
            "ID", "任务号", "委托单 ID", "起始段 ID", "目标段 ID", "枢纽 ID", "转运方式",
            "状态", "资源 ID", "计划时间", "实际时间", "申请单号", "备注"
    );

    private final TransshipmentService delegate;

    public byte[] export(Long tenantId, String status, Long orderId, String format) {
        String fmt = format == null || format.isBlank() ? "xlsx" : format.trim().toLowerCase();
        if (!"xlsx".equals(fmt) && !"pdf".equals(fmt)) {
            throw new HandlingException(HandlingErrorCode.PARAM_INVALID,
                    "不支持的导出格式: " + format);
        }
        List<HandlingDtos.TaskView> rows = delegate.list(tenantId, status, orderId);
        List<List<Object>> table = new ArrayList<>(rows.size());
        for (HandlingDtos.TaskView v : rows) {
            table.add(Arrays.asList(
                    v.id(), v.taskNo(), v.orderId(), v.fromSegmentId(), v.toSegmentId(),
                    v.transitHubId(), v.tsMode(), v.tsStatus(), v.resourceId(),
                    v.plannedAt(), v.actualAt(), v.requestId(), v.remark()
            ));
        }
        return "pdf".equals(fmt)
                ? ExportSupport.pdf("转运任务导出", HEADERS, table)
                : ExportSupport.xlsx("转运任务", HEADERS, table);
    }
}
