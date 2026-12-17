package com.lumen.reverse.service;

import com.lumen.common.export.ExportSupport;
import com.lumen.reverse.ReverseErrorCode;
import com.lumen.reverse.ReverseException;
import com.lumen.reverse.dto.ReverseDtos;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 逆向导出服务（4.33）：两个只读导出方法，共用 {@link ExportSupport} 与 format 校验口径。
 *
 * <ul>
 *   <li>{@link #exportRequests}：退货申请 12 列，复用 {@link ReturnRequestService#list}；</li>
 *   <li>{@link #exportOrders}：逆向单 7 列，复用 {@link ReturnOrderService#list}（不展开 items）。</li>
 * </ul>
 *
 * <p>format 先校验再取数，非法抛 {@link ReverseErrorCode#PARAM_INVALID}；列用 {@link Arrays#asList} 容忍空值。
 */
@Service
@RequiredArgsConstructor
public class ReverseExportService {
    private static final List<String> REQUEST_HEADERS = List.of(
            "ID", "退货单号", "申请单号", "客户 ID", "委托单 ID", "退货类型",
            "原因", "退货数量", "状态", "审批人 ID", "逆向单 ID", "审批时间"
    );
    private static final List<String> ORDER_HEADERS = List.of(
            "ID", "逆向单号", "退货申请 ID", "来源类型", "状态", "退回运费", "退款金额"
    );

    private final ReturnRequestService requestDelegate;
    private final ReturnOrderService orderDelegate;

    public byte[] exportRequests(Long tenantId, String status, Long customerId, String format) {
        String fmt = normalizeFormat(format);
        List<ReverseDtos.RequestView> rows = requestDelegate.list(tenantId, status, customerId);
        List<List<Object>> table = new ArrayList<>(rows.size());
        for (ReverseDtos.RequestView v : rows) {
            table.add(Arrays.asList(
                    v.id(), v.returnNo(), v.requestId(), v.customerId(), v.orderId(),
                    v.returnType(), v.reason(), v.returnQty(), v.requestStatus(),
                    v.approverId(), v.returnOrderId(), v.decisionAt()
            ));
        }
        return "pdf".equals(fmt)
                ? ExportSupport.pdf("退货申请导出", REQUEST_HEADERS, table)
                : ExportSupport.xlsx("退货申请", REQUEST_HEADERS, table);
    }

    public byte[] exportOrders(Long tenantId, String status, Long requestId, String format) {
        String fmt = normalizeFormat(format);
        List<ReverseDtos.OrderView> rows = orderDelegate.list(tenantId, status, requestId);
        List<List<Object>> table = new ArrayList<>(rows.size());
        for (ReverseDtos.OrderView v : rows) {
            table.add(Arrays.asList(
                    v.id(), v.returnOrderNo(), v.requestRef(), v.originType(),
                    v.returnOrderStatus(), v.returnFreight(), v.refundAmount()
            ));
        }
        return "pdf".equals(fmt)
                ? ExportSupport.pdf("逆向单导出", ORDER_HEADERS, table)
                : ExportSupport.xlsx("逆向单", ORDER_HEADERS, table);
    }

    private static String normalizeFormat(String format) {
        String fmt = format == null || format.isBlank() ? "xlsx" : format.trim().toLowerCase();
        if (!"xlsx".equals(fmt) && !"pdf".equals(fmt)) {
            throw new ReverseException(ReverseErrorCode.PARAM_INVALID,
                    "不支持的导出格式: " + format);
        }
        return fmt;
    }
}
