package com.lumen.quotation.service.hook;

import com.lumen.quotation.service.QuoteContext;
import org.springframework.stereotype.Component;

/** 默认自动报价策略：客户级配置尚未落库 ⇒ 一律关闭（失败即安全）. */
@Component
public class DefaultAutoQuotePolicy implements AutoQuotePolicy {
    @Override
    public boolean allowed(QuoteContext context) {
        return false;
    }
}
