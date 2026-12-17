package com.lumen.segment.service;

import com.lumen.common.export.ExportSupport;
import com.lumen.segment.SegmentErrorCode;
import com.lumen.segment.SegmentException;
import com.lumen.segment.dto.SegmentDtos;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 运输段导出服务（4.32）：按当前筛选取 {@link SegmentService#list}，
 * 映射主表 14 列后交给通用 {@link ExportSupport} 生成 xlsx / pdf。
 *
 * <p>范式与 4.28-4.31 一致：format 先校验再取数，列用 {@link Arrays#asList} 容忍空值。
 */
@Service
@RequiredArgsConstructor
public class SegmentExportService {
    private static final List<String> HEADERS = List.of(
            "ID", "段号", "委托单 ID", "段序", "运输模式", "起点 ID", "终点 ID", "承运人 ID",
            "ETD", "ETA", "状态", "交接事件", "申请单号", "备注"
    );

    private final SegmentService delegate;

    public byte[] export(Long tenantId, String status, Long orderId, String mode, String format) {
        String fmt = format == null || format.isBlank() ? "xlsx" : format.trim().toLowerCase();
        if (!"xlsx".equals(fmt) && !"pdf".equals(fmt)) {
            throw new SegmentException(SegmentErrorCode.PARAM_INVALID,
                    "不支持的导出格式: " + format);
        }
        List<SegmentDtos.View> rows = delegate.list(tenantId, status, orderId, mode);
        List<List<Object>> table = new ArrayList<>(rows.size());
        for (SegmentDtos.View v : rows) {
            table.add(Arrays.asList(
                    v.id(), v.segmentNoLabel(), v.orderId(), v.segmentNo(), v.segmentMode(),
                    v.originId(), v.destId(), v.carrierId(), v.etd(), v.eta(),
                    v.segmentStatus(), v.handoverEventId(), v.requestId(), v.remark()
            ));
        }
        return "pdf".equals(fmt)
                ? ExportSupport.pdf("运输段导出", HEADERS, table)
                : ExportSupport.xlsx("运输段", HEADERS, table);
    }
}
