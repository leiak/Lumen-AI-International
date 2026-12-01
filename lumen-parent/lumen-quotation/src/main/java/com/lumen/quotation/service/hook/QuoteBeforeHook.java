package com.lumen.quotation.service.hook;

import com.lumen.quotation.service.QuoteContext;

/** EP-1 计算前钩子. 抛异常 ⇒ 整次计算失败，不落草稿. */
public interface QuoteBeforeHook {
    void enrich(QuoteContext context);
}
