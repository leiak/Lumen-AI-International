package com.lumen.quotation.service;

import com.lumen.quotation.service.hook.AutoQuotePolicy;
import com.lumen.quotation.service.hook.QuoteAfterHook;
import com.lumen.quotation.service.hook.QuoteBeforeHook;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * EP-1 钩子编排：前置钩子 → 纯计算 → 后置钩子（按 @Order 顺序）.
 * 任一钩子抛异常 ⇒ 整体失败，不落草稿。
 */
@Component
@RequiredArgsConstructor
public class QuotePipeline {
    private final List<QuoteBeforeHook> beforeHooks;
    private final List<QuoteAfterHook> afterHooks;
    private final AutoQuotePolicy autoQuotePolicy;

    public QuoteResult compute(QuoteContext context, List<FeeRule> rules) {
        for (QuoteBeforeHook hook : beforeHooks) hook.enrich(context);
        QuoteResult result = QuotationCalculator.calculate(context, rules);
        for (QuoteAfterHook hook : afterHooks) result = hook.validate(result, context);
        return result;
    }

    public boolean autoAllowed(QuoteContext context) {
        return autoQuotePolicy.allowed(context);
    }
}
