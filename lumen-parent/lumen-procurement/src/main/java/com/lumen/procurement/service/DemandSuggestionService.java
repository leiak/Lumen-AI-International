package com.lumen.procurement.service;

import java.math.BigDecimal;

/**
 * 需求预测建议事件源（4.47）。
 *
 * <p>需求预测模块（文档 22）落地后通过本服务把「采购建议」输出给采购域：
 * 本服务只发 {@code pu.demandSuggested} 事件，真正的采购申请由
 * {@code DemandSuggestedListener} 订阅生成，保证事件链路可审计、可重试、幂等。
 */
public interface DemandSuggestionService {

    /** 建议视图（含确定性 requestId，供调用方回显/追踪）。 */
    record SuggestionView(String requestId, String sku, BigDecimal qty, BigDecimal unitPrice,
                          String currencyCode, String sourceRef) {}

    SuggestionView suggest(Long tenantId, String sku, BigDecimal qty, BigDecimal unitPrice,
                           String currencyCode, String sourceRef, Long requestedBy);
}
