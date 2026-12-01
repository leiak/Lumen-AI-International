package com.lumen.quotation.service.hook;

import com.lumen.quotation.QuotationErrorCode;
import com.lumen.quotation.QuotationException;
import com.lumen.quotation.service.QuoteContext;
import com.lumen.quotation.service.QuotePipeline;
import com.lumen.quotation.service.QuoteResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("EP-1 钩子与毛利护栏")
class DefaultMarginGuardTest {

    @Test
    @DisplayName("毛利 5% < 8% ⇒ 标记 needsApproval")
    void belowFloor_marksNeedsApproval() {
        QuoteResult out = new DefaultMarginGuard(new BigDecimal("0.08"))
            .validate(result("0.0500"), context());

        assertThat(out.needsApproval()).isTrue();
    }

    @Test
    @DisplayName("毛利恰好 8% ⇒ 无需审批（边界）")
    void exactlyFloor_passes() {
        QuoteResult out = new DefaultMarginGuard(new BigDecimal("0.08"))
            .validate(result("0.0800"), context());

        assertThat(out.needsApproval()).isFalse();
    }

    @Test
    @DisplayName("前置钩子拒绝零售价 ⇒ 计算整体失败，不落草稿")
    void beforeHookRejectRetailPrice() {
        QuotePipeline pipeline = new QuotePipeline(
            List.of(ctx -> { throw new QuotationException(QuotationErrorCode.PARAM_INVALID, "零售价禁止报价"); }),
            List.of(), new DefaultAutoQuotePolicy());

        assertThatThrownBy(() -> pipeline.compute(context(), List.of()))
            .isInstanceOf(QuotationException.class)
            .hasMessageContaining("零售价");
    }

    @Test
    @DisplayName("AutoQuotePolicy 默认关闭（客户级配置缺失）")
    void autoQuotePolicy_defaultOff() {
        assertThat(new DefaultAutoQuotePolicy().allowed(context())).isFalse();
    }

    private static QuoteResult result(String margin) {
        BigDecimal m = new BigDecimal(margin);
        BigDecimal profit = new BigDecimal("100").multiply(m);
        return new QuoteResult(List.of(), new BigDecimal("100"), BigDecimal.ZERO,
            new BigDecimal("100"), new BigDecimal("100").subtract(profit), profit, m, "PUBLIC");
    }

    private static QuoteContext context() {
        return new QuoteContext(1L, 9L, "USD", LocalDate.of(2026, 12, 20),
            "SHA", "LAX", "40HC", 1, BigDecimal.ONE,
            BigDecimal.TEN, BigDecimal.ONE, BigDecimal.ZERO);
    }
}
