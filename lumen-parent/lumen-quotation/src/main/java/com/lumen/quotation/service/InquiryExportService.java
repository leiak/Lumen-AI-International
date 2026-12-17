package com.lumen.quotation.service;

import com.lumen.common.export.ExportSupport;
import com.lumen.quotation.QuotationErrorCode;
import com.lumen.quotation.QuotationException;
import com.lumen.quotation.dto.InquiryDtos;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 询价导出服务（4.30）：按当前筛选取 {@link InquiryService#list}，
 * 映射主表 17 列后交通用 {@link ExportSupport} 生成 xlsx / pdf。
 *
 * <p>范式与 4.28 报关、4.29 委托单一致：format 先校验再取数（非法格式不查库），
 * 缺省 xlsx，非法抛 {@link QuotationErrorCode#PARAM_INVALID}。不展开 cargo 明细。
 */
@Service
@RequiredArgsConstructor
public class InquiryExportService {
    private static final List<String> HEADERS = List.of(
            "ID", "询价号", "状态", "客户 ID", "联系人", "联系电话", "起运港", "目的港",
            "ETD", "货好日期", "加急", "SLA 到期", "响应时间", "分配销售", "采纳报价", "转委托单", "备注"
    );

    private final InquiryService delegate;

    public byte[] export(Long tenantId, String status, Long customerId, String format) {
        String fmt = format == null || format.isBlank() ? "xlsx" : format.trim().toLowerCase();
        if (!"xlsx".equals(fmt) && !"pdf".equals(fmt)) {
            throw new QuotationException(QuotationErrorCode.PARAM_INVALID,
                    "不支持的导出格式: " + format);
        }
        List<InquiryDtos.View> rows = delegate.list(tenantId, status, customerId);
        List<List<Object>> table = new ArrayList<>(rows.size());
        for (InquiryDtos.View v : rows) {
            table.add(Arrays.asList(
                    v.id(), v.inquiryNo(), v.inquiryStatus(), v.customerId(),
                    v.contactName(), v.contactPhone(), v.originPort(), v.destPort(),
                    v.etd(), v.cargoReadyDate(), v.urgentFlag(),
                    v.slaDueAt(), v.respondedAt(), v.assignedSalesId(), v.acceptedQuotationId(),
                    v.convertedOrderId(), v.remark()
            ));
        }
        return "pdf".equals(fmt)
                ? ExportSupport.pdf("询价单导出", HEADERS, table)
                : ExportSupport.xlsx("询价单", HEADERS, table);
    }
}
