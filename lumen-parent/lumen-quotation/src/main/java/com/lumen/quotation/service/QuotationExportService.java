package com.lumen.quotation.service;

import com.lumen.common.export.ExportSupport;
import com.lumen.quotation.QuotationErrorCode;
import com.lumen.quotation.QuotationException;
import com.lumen.quotation.dto.QuotationDtos;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 报价导出服务（4.30）：按当前筛选取 {@link QuotationService#list}，
 * 映射主表 18 列后交通用 {@link ExportSupport} 生成 xlsx / pdf。
 *
 * <p>不展开 items 明细；format 先校验再取数，非法抛 {@link QuotationErrorCode#PARAM_INVALID}。
 */
@Service
@RequiredArgsConstructor
public class QuotationExportService {
    private static final List<String> HEADERS = List.of(
            "ID", "报价单号", "询价 ID", "客户 ID", "报价状态", "审批状态",
            "小计金额", "折扣金额", "报价总额", "成本合计", "毛利", "毛利率",
            "币种", "有效期至", "锁定汇率", "锁汇日期", "锁价时间", "转委托单"
    );

    private final QuotationService delegate;

    public byte[] export(Long tenantId, String status, Long customerId, String format) {
        String fmt = format == null || format.isBlank() ? "xlsx" : format.trim().toLowerCase();
        if (!"xlsx".equals(fmt) && !"pdf".equals(fmt)) {
            throw new QuotationException(QuotationErrorCode.PARAM_INVALID,
                    "不支持的导出格式: " + format);
        }
        List<QuotationDtos.View> rows = delegate.list(tenantId, status, customerId);
        List<List<Object>> table = new ArrayList<>(rows.size());
        for (QuotationDtos.View v : rows) {
            table.add(Arrays.asList(
                    v.id(), v.quotationNo(), v.inquiryId(), v.customerId(),
                    v.quotationStatus(), v.approvalStatus(),
                    v.subtotalAmount(), v.discountAmount(), v.totalAmount(), v.costTotal(),
                    v.grossProfit(), v.grossMarginPct(),
                    v.currencyCode(), v.validUntil(), v.lockedFxRate(), v.lockRateDate(),
                    v.priceLockedAt(), v.convertedOrderId()
            ));
        }
        return "pdf".equals(fmt)
                ? ExportSupport.pdf("报价单导出", HEADERS, table)
                : ExportSupport.xlsx("报价单", HEADERS, table);
    }
}
