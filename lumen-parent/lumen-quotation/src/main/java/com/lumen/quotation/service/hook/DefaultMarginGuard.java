package com.lumen.quotation.service.hook;

import com.lumen.quotation.service.QuoteContext;
import com.lumen.quotation.service.QuoteResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * 默认毛利护栏：低于阈值标记 needsApproval（不涨价、不直接拒绝）.
 * 阈值与 {@code quotation.gross_margin_floor} 同口径：0.08 = 8%.
 */
@Component
@Order(100)
public class DefaultMarginGuard implements QuoteAfterHook {
    private final BigDecimal floor;

    public DefaultMarginGuard(@Value("${quotation.gross_margin_floor:0.08}") BigDecimal floor) {
        this.floor = floor;
    }

    @Override
    public QuoteResult validate(QuoteResult result, QuoteContext context) {
        if (result.grossMarginPct().compareTo(floor) >= 0) {
            return result;
        }
        return new QuoteResult(result.lines(), result.subtotalAmount(), result.discountAmount(),
            result.totalAmount(), result.costTotal(), result.grossProfit(),
            result.grossMarginPct(), result.rateSource(), true);
    }
}
