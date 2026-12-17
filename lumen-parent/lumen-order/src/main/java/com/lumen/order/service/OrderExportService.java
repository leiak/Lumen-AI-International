package com.lumen.order.service;

import com.lumen.common.export.ExportSupport;
import com.lumen.order.dto.OrderView;
import com.lumen.order.error.OrderErrorCode;
import com.lumen.order.exception.OrderException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 委托单导出服务（4.29）：按当前筛选取 {@link OrderService#listForExport}，
 * 映射 17 个主表列后交通用 {@link ExportSupport} 生成 xlsx / pdf。
 *
 * <p>范式与 4.28 报关导出一致：format 先校验再取数（非法格式不查库），
 * 缺省 xlsx，非法抛 {@link OrderErrorCode#ENUM_VALUE_INVALID}。
 */
@Service
@RequiredArgsConstructor
public class OrderExportService {
    private static final List<String> HEADERS = List.of(
            "ID", "委托单号", "客户 ID", "业务类型", "贸易方向", "贸易条款", "服务类型",
            "起运地", "目的地", "件数", "重量(kg)", "体积(m³)", "状态", "结算币种",
            "ETD", "ETA", "创建时间"
    );

    private final OrderService delegate;

    public byte[] export(String status, Long customerId, String orderNo, String businessType,
                         String format) {
        String fmt = format == null || format.isBlank() ? "xlsx" : format.trim().toLowerCase();
        if (!"xlsx".equals(fmt) && !"pdf".equals(fmt)) {
            throw new OrderException(OrderErrorCode.ENUM_VALUE_INVALID, "不支持的导出格式: " + format);
        }
        List<OrderView> rows = delegate.listForExport(status, customerId, orderNo, businessType);
        List<List<Object>> table = new ArrayList<>(rows.size());
        for (OrderView v : rows) {
            table.add(Arrays.asList(
                    v.id(), v.orderNo(), v.customerId(), v.businessType(), v.tradeDirection(),
                    v.incoterms(), v.serviceType(), v.originAddress(), v.destAddress(),
                    v.totalQty(), v.totalWeightKg(), v.totalVolumeCbm(), v.orderStatus(),
                    v.settlementCurrency(), v.etd(), v.eta(), v.createdAt()
            ));
        }
        return "pdf".equals(fmt)
                ? ExportSupport.pdf("委托单导出", HEADERS, table)
                : ExportSupport.xlsx("委托单", HEADERS, table);
    }
}
