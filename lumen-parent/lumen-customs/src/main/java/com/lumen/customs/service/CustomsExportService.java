package com.lumen.customs.service;

import com.lumen.common.export.ExportSupport;
import com.lumen.customs.CustomsErrorCode;
import com.lumen.customs.CustomsException;
import com.lumen.customs.dto.CustomsDtos;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 报关单导出服务（4.28）：按当前筛选条件取 {@link CustomsDeclarationService#list}，
 * 映射主表 14 列后交给通用 {@link ExportSupport} 生成 xlsx / pdf 字节。
 *
 * <p>独立出来而非塞进 {@code CustomsDeclarationServiceImpl}：后者已聚合 7 个依赖、
 * 职责是生命周期状态机；导出是只读视图转换，单独类便于单测（mock list 即可）。
 */
@Service
@RequiredArgsConstructor
public class CustomsExportService {
    /** 与 admin-web 报关列表列顺序一致的主表字段。 */
    private static final List<String> HEADERS = List.of(
            "报关单号", "海关编号", "委托单 ID", "申报类型", "状态",
            "申报金额", "税额", "单证状态", "申报时间", "放行时间",
            "申请单号", "备注"
    );

    private final CustomsDeclarationService delegate;

    /** 导出字节：format 缺省/空白按 xlsx；其余非法值抛 PARAM_INVALID。 */
    public byte[] export(Long tenantId, String status, Long orderId, String format) {
        String fmt = format == null || format.isBlank() ? "xlsx" : format.trim().toLowerCase();
        // 先校验格式再取数——非法格式不该查库（与测试断言、最小副作用原则一致）。
        if (!"xlsx".equals(fmt) && !"pdf".equals(fmt)) {
            throw new CustomsException(CustomsErrorCode.PARAM_INVALID,
                    "不支持的导出格式: " + format);
        }
        List<CustomsDtos.View> rows = delegate.list(tenantId, status, orderId);
        List<List<Object>> table = new ArrayList<>(rows.size());
        for (CustomsDtos.View v : rows) {
            table.add(Arrays.asList(
                    v.declarationNo(), v.customsNo(), v.orderId(), v.declarationType(),
                    v.declarationStatus(), v.totalDeclValue(), v.totalTax(), v.docStatus(),
                    v.declareAt(), v.releaseAt(), v.requestId(), v.remark()
            ));
        }
        return "pdf".equals(fmt)
                ? ExportSupport.pdf("报关单导出", HEADERS, table)
                : ExportSupport.xlsx("报关单", HEADERS, table);
    }
}
