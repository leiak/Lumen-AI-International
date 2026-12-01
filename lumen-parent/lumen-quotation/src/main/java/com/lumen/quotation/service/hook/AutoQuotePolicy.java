package com.lumen.quotation.service.hook;

import com.lumen.quotation.service.QuoteContext;

/** 自动报价开关：默认关闭，客户级配置缺失时不自动发送. */
public interface AutoQuotePolicy {
    boolean allowed(QuoteContext context);
}
