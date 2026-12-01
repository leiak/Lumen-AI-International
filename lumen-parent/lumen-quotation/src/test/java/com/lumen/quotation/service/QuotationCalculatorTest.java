package com.lumen.quotation.service;

import com.lumen.quotation.QuotationErrorCode;
import com.lumen.quotation.QuotationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("QuotationCalculator (EP-1 纯函数)")
class QuotationCalculatorTest {

    @Test
    @DisplayName("协议价胜过专属/公开/市场基准")
    void contractBeatsAll() {
        List<FeeRule> rules = List.of(
            rule("OCEAN_FREIGHT", "TICKET", "100", "80", RateMatcher.MARKET, "2026-01-01"),
            rule("OCEAN_FREIGHT", "TICKET", "110", "90", RateMatcher.PUBLIC, "2026-01-01"),
            rule("OCEAN_FREIGHT", "TICKET", "120", "95", RateMatcher.CUSTOMER, "2026-01-01"),
            rule("OCEAN_FREIGHT", "TICKET", "130", "100", RateMatcher.CONTRACT, "2026-01-01"));

        QuoteResult result = QuotationCalculator.calculate(ctx(), rules);

        assertThat(result.lines()).hasSize(1);
        assertThat(result.lines().get(0).rateSource()).isEqualTo(RateMatcher.CONTRACT);
        assertThat(result.lines().get(0).unitPrice()).isEqualByComparingTo("130");
    }

    @Test
    @DisplayName("同档 valid_from 新胜旧")
    void newerValidFromWins() {
        List<FeeRule> rules = List.of(
            rule("OCEAN_FREIGHT", "TICKET", "100", null, RateMatcher.CUSTOMER, "2026-01-01"),
            rule("OCEAN_FREIGHT", "TICKET", "120", null, RateMatcher.CUSTOMER, "2026-06-01"));

        QuoteResult result = QuotationCalculator.calculate(ctx(), rules);

        assertThat(result.lines()).hasSize(1);
        assertThat(result.lines().get(0).unitPrice()).isEqualByComparingTo("120");
    }

    @Test
    @DisplayName("同 fee_type 只留一条，不同 fee_type 各自保留")
    void dedupeByFeeType() {
        List<FeeRule> rules = List.of(
            rule("OCEAN_FREIGHT", "TICKET", "100", null, RateMatcher.CONTRACT, "2026-01-01"),
            rule("OCEAN_FREIGHT", "TICKET", "110", null, RateMatcher.CONTRACT, "2026-01-01"),
            rule("DOC_FEE", "TICKET", "30", null, RateMatcher.PUBLIC, "2026-01-01"));

        QuoteResult result = QuotationCalculator.calculate(ctx(), rules);

        assertThat(result.lines()).hasSize(2);
        assertThat(result.lines()).extracting(QuoteLine::feeType)
            .containsExactly("OCEAN_FREIGHT", "DOC_FEE");
    }

    @Test
    @DisplayName("百分比附加费以售价小计为基数")
    void percentUsesSubtotalAsBase() {
        List<FeeRule> rules = List.of(
            rule("OCEAN_FREIGHT", "TICKET", "100", "80", RateMatcher.PUBLIC, "2026-01-01"),
            rule("FUEL_SURCHARGE", "PERCENT", "0.05", null, RateMatcher.PUBLIC, "2026-01-01"));

        QuoteResult result = QuotationCalculator.calculate(ctx(), rules);

        assertThat(result.subtotalAmount()).isEqualByComparingTo("105.00");
        assertThat(result.totalAmount()).isEqualByComparingTo("105.00");
        assertThat(result.lines().get(1).qty()).isEqualByComparingTo("100.00");
        assertThat(result.lines().get(1).amount()).isEqualByComparingTo("5.00");
    }

    @Test
    @DisplayName("qty × unit_price 两位小数 HALF_UP")
    void qtyTimesPriceRoundedToTwoDecimals() {
        QuoteContext context = new QuoteContext(1L, 9L, "USD", LocalDate.of(2026, 12, 20),
            "SHA", "LAX", "40HC", 2, new BigDecimal("10"),
            new BigDecimal("1000"), new BigDecimal("1.234"), BigDecimal.ZERO);

        QuoteResult result = QuotationCalculator.calculate(context,
            List.of(rule("OCEAN_FREIGHT", "CBM", "10.005", null, RateMatcher.PUBLIC, "2026-01-01")));

        assertThat(result.lines().get(0).amount()).isEqualByComparingTo("12.35");
    }

    @Test
    @DisplayName("total = subtotal - discount")
    void totalIsSubtotalMinusDiscount() {
        QuoteContext context = new QuoteContext(1L, 9L, "USD", LocalDate.of(2026, 12, 20),
            "SHA", "LAX", "40HC", 2, new BigDecimal("10"),
            new BigDecimal("1000"), new BigDecimal("10"), new BigDecimal("15"));

        QuoteResult result = QuotationCalculator.calculate(context, List.of(
            rule("A", "TICKET", "60", null, RateMatcher.PUBLIC, "2026-01-01"),
            rule("B", "TICKET", "40", null, RateMatcher.PUBLIC, "2026-01-01")));

        assertThat(result.subtotalAmount()).isEqualByComparingTo("100.00");
        assertThat(result.discountAmount()).isEqualByComparingTo("15.00");
        assertThat(result.totalAmount()).isEqualByComparingTo("85.00");
    }

    @Test
    @DisplayName("成本与毛利：售价 100 / 成本 80 ⇒ 毛利 20 / 毛利率 0.2000")
    void costAndMargin() {
        QuoteResult result = QuotationCalculator.calculate(ctx(),
            List.of(rule("A", "TICKET", "100", "80", RateMatcher.PUBLIC, "2026-01-01")));

        assertThat(result.costTotal()).isEqualByComparingTo("80.00");
        assertThat(result.grossProfit()).isEqualByComparingTo("20.00");
        assertThat(result.grossMarginPct()).isEqualByComparingTo("0.2000");
    }

    @Test
    @DisplayName("售价为 0 抛 QUOTATION_ZERO_PRICE")
    void zeroPriceRejected() {
        assertThatThrownBy(() -> QuotationCalculator.calculate(ctx(),
            List.of(rule("A", "TICKET", "0", null, RateMatcher.PUBLIC, "2026-01-01"))))
            .isInstanceOf(QuotationException.class)
            .extracting(e -> ((QuotationException) e).getErrorCode())
            .isEqualTo(QuotationErrorCode.QUOTATION_ZERO_PRICE);
    }

    private static QuoteContext ctx() {
        return new QuoteContext(1L, 9L, "USD", LocalDate.of(2026, 12, 20),
            "SHA", "LAX", "40HC", 2, new BigDecimal("10"),
            new BigDecimal("1000"), new BigDecimal("10"), BigDecimal.ZERO);
    }

    private static FeeRule rule(String feeType, String basis, String price, String cost,
                                String source, String validFrom) {
        return new FeeRule(feeType, feeType, "BASE", basis,
            new BigDecimal(price), cost == null ? null : new BigDecimal(cost),
            "USD", source, LocalDate.parse(validFrom), null);
    }
}
