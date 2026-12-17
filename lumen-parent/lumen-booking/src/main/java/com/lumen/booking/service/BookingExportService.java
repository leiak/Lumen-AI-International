package com.lumen.booking.service;

import com.lumen.booking.BookingErrorCode;
import com.lumen.booking.BookingException;
import com.lumen.booking.dto.BookingDtos;
import com.lumen.common.export.ExportSupport;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 订舱导出服务（4.31）：按当前筛选取 {@link BookingService#list}，
 * 映射主表 18 列后交给通用 {@link ExportSupport} 生成 xlsx / pdf。
 *
 * <p>范式与 4.28 报关 / 4.29 委托单 / 4.30 报价一致：format 先校验再取数，
 * 列用 {@link Arrays#asList} 容忍空值（{@code List.of} 不接受 null）。
 */
@Service
@RequiredArgsConstructor
public class BookingExportService {
    private static final List<String> HEADERS = List.of(
            "ID", "订舱号", "委托单 ID", "承运人 ID", "状态", "订舱渠道", "确认号", "申请单号",
            "ETD", "ETA", "备注", "船名", "航次", "起运港", "目的港", "截关时间", "合约号", "分配舱位"
    );

    private final BookingService delegate;

    public byte[] export(Long tenantId, String status, Long orderId, String format) {
        String fmt = format == null || format.isBlank() ? "xlsx" : format.trim().toLowerCase();
        if (!"xlsx".equals(fmt) && !"pdf".equals(fmt)) {
            throw new BookingException(BookingErrorCode.PARAM_INVALID,
                    "不支持的导出格式: " + format);
        }
        List<BookingDtos.View> rows = delegate.list(tenantId, status, orderId);
        List<List<Object>> table = new ArrayList<>(rows.size());
        for (BookingDtos.View v : rows) {
            table.add(Arrays.asList(
                    v.id(), v.bookingNo(), v.orderId(), v.carrierId(),
                    v.bookingStatus(), v.bookingChannel(), v.bookingConfirmNo(), v.requestId(),
                    v.etd(), v.eta(), v.remark(), v.vesselName(), v.voyageNo(), v.originPort(),
                    v.destPort(), v.cutOffAt(), v.contractNo(), v.allocatedSpace()
            ));
        }
        return "pdf".equals(fmt)
                ? ExportSupport.pdf("订舱单导出", HEADERS, table)
                : ExportSupport.xlsx("订舱单", HEADERS, table);
    }
}
