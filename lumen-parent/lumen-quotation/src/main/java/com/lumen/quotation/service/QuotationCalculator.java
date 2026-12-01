package com.lumen.quotation.service;

import com.lumen.quotation.QuotationErrorCode;
import com.lumen.quotation.QuotationException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * EP-1 报价计算引擎（纯函数）.
 *
 * <p>不注入 service、不读库、不调 now()；时间由 {@link QuoteContext} 传入。
 * 金额一律 2 位小数 HALF_UP，毛利率 4 位小数。
 */
public final class QuotationCalculator {
    private QuotationCalculator() {}

    private static final int TWO = 2;
    private static final int FOUR = 4;

    public static QuoteResult calculate(QuoteContext context, List<FeeRule> candidates) {
        List<FeeRule> rules = RateMatcher.match(context, candidates);
        List<QuoteLine> lines = new ArrayList<>();
        BigDecimal subtotal = BigDecimal.ZERO;

        // 先算非百分比项，得到「售价小计」作为百分比附加费的基数
        for (FeeRule rule : rules) {
            if ("PERCENT".equalsIgnoreCase(rule.calcBasis())) continue;
            BigDecimal qty = context == null ? BigDecimal.ONE : context.qtyFor(rule.calcBasis(), BigDecimal.ZERO);
            BigDecimal amount = money(qty.multiply(nz(rule.unitPrice())));
            BigDecimal cost = nz(rule.costUnitPrice()).signum() == 0
                ? null : money(qty.multiply(rule.costUnitPrice()));
            lines.add(new QuoteLine(rule.feeType(), rule.feeName(), rule.feeCategory(),
                rule.calcBasis(), qty, nz(rule.unitPrice()), amount, cost,
                rule.currencyCode(), rule.rateSource(), rule.supplierId()));
            subtotal = subtotal.add(amount);
        }

        // 再算百分比项：unitPrice 存比率（0.05），qty 存基数金额，仍走同一乘法
        for (FeeRule rule : rules) {
            if (!"PERCENT".equalsIgnoreCase(rule.calcBasis())) continue;
            BigDecimal base = subtotal;
            BigDecimal amount = money(base.multiply(nz(rule.unitPrice())));
            BigDecimal cost = nz(rule.costUnitPrice()).signum() == 0
                ? null : money(base.multiply(rule.costUnitPrice()));
            lines.add(new QuoteLine(rule.feeType(), rule.feeName(), rule.feeCategory(),
                rule.calcBasis(), base, nz(rule.unitPrice()), amount, cost,
                rule.currencyCode(), rule.rateSource(), rule.supplierId()));
            subtotal = subtotal.add(amount);
        }

        BigDecimal discount = context == null ? BigDecimal.ZERO : nz(context.discountAmount());
        BigDecimal total = money(subtotal.subtract(discount));
        if (total.signum() == 0) {
            throw new QuotationException(QuotationErrorCode.QUOTATION_ZERO_PRICE, "售价为 0，不能出报价");
        }

        BigDecimal costTotal = BigDecimal.ZERO;
        for (QuoteLine line : lines) {
            if (line.costAmount() != null) costTotal = costTotal.add(line.costAmount());
        }
        BigDecimal grossProfit = money(total.subtract(costTotal));
        // 毛利率以「比率」存储（0.08 = 8%），与 quotation.gross_margin_floor 默认值同口径
        BigDecimal margin = grossProfit.divide(total, FOUR, RoundingMode.HALF_UP);

        String rateSource = rules.stream()
            .min(Comparator.comparingInt(r -> RateMatcher.priority(r.rateSource())))
            .map(FeeRule::rateSource)
            .orElse(null);

        return new QuoteResult(List.copyOf(lines), money(subtotal), money(discount), total,
            money(costTotal), grossProfit, margin, rateSource);
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(TWO, RoundingMode.HALF_UP);
    }

    private static BigDecimal nz(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
