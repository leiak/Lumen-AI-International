package com.lumen.quotation.service.hook;

import com.lumen.quotation.service.QuoteContext;
import com.lumen.quotation.service.QuoteResult;

/** EP-1 计算后钩子. 可返回新结果（如标记需要审批）；抛异常 ⇒ 整次计算失败. */
public interface QuoteAfterHook {
    QuoteResult validate(QuoteResult result, QuoteContext context);
}
