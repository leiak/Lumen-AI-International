package com.lumen.forecast.service;

import com.lumen.forecast.ForecastErrorCode;
import com.lumen.forecast.ForecastException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 4.55 货量预测计算器单测（纯 JUnit）：SMA + 总体标准差区间 + 期间对齐. */
@DisplayName("ForecastCalculator 计算器单测")
class ForecastCalculatorTest {

    private static List<BigDecimal> bd(String... values) {
        return java.util.Arrays.stream(values).map(BigDecimal::new).toList();
    }

    @Test
    @DisplayName("期间首末/平移：DAY / WEEK(周一~周日) / MONTH / 跨年")
    void periodBoundaries() {
        assertThat(ForecastCalculator.periodStart(LocalDate.of(2026, 12, 29), "DAY"))
                .isEqualTo(LocalDate.of(2026, 12, 29));
        assertThat(ForecastCalculator.periodEnd(LocalDate.of(2026, 12, 29), "DAY"))
                .isEqualTo(LocalDate.of(2026, 12, 29));

        // 2026-12-30 是周三 → 周一 2026-12-28 ~ 周日 2027-01-03
        assertThat(ForecastCalculator.periodStart(LocalDate.of(2026, 12, 30), "WEEK"))
                .isEqualTo(LocalDate.of(2026, 12, 28));
        assertThat(ForecastCalculator.periodEnd(LocalDate.of(2026, 12, 28), "WEEK"))
                .isEqualTo(LocalDate.of(2027, 1, 3));

        assertThat(ForecastCalculator.periodStart(LocalDate.of(2027, 1, 15), "MONTH"))
                .isEqualTo(LocalDate.of(2027, 1, 1));
        assertThat(ForecastCalculator.periodEnd(LocalDate.of(2027, 1, 1), "MONTH"))
                .isEqualTo(LocalDate.of(2027, 1, 31));
        assertThat(ForecastCalculator.periodEnd(LocalDate.of(2028, 2, 1), "MONTH"))
                .isEqualTo(LocalDate.of(2028, 2, 29));

        assertThat(ForecastCalculator.plusPeriods(LocalDate.of(2026, 12, 1), "MONTH", 1))
                .isEqualTo(LocalDate.of(2027, 1, 1));
        assertThat(ForecastCalculator.plusPeriods(LocalDate.of(2027, 1, 1), "MONTH", -3))
                .isEqualTo(LocalDate.of(2026, 10, 1));
        assertThat(ForecastCalculator.plusPeriods(LocalDate.of(2026, 12, 28), "WEEK", -1))
                .isEqualTo(LocalDate.of(2026, 12, 21));
    }

    @Test
    @DisplayName("样本 [10,20,30] 90% 置信：forecast=20.0000, 区间 6.5686~33.4314")
    void smaWithConfidenceInterval() {
        ForecastCalculator.Interval r = ForecastCalculator.calculate(bd("10", "20", "30"), 3, 90);
        assertThat(r.forecast()).isEqualByComparingTo("20.0000");
        assertThat(r.lower()).isEqualByComparingTo("6.5686");
        assertThat(r.upper()).isEqualByComparingTo("33.4314");
        assertThat(r.forecast().scale()).isEqualTo(4);
        assertThat(r.lower().scale()).isEqualTo(4);
        assertThat(r.upper().scale()).isEqualTo(4);
        assertThat(r.lower()).isLessThanOrEqualTo(r.forecast());
        assertThat(r.upper()).isGreaterThanOrEqualTo(r.forecast());
    }

    @Test
    @DisplayName("单样本 [50]：σ=0 → forecast=lower=upper=50.0000")
    void singleSampleHasZeroWidth() {
        ForecastCalculator.Interval r = ForecastCalculator.calculate(bd("50"), 2, 95);
        assertThat(r.forecast()).isEqualByComparingTo("50.0000");
        assertThat(r.lower()).isEqualByComparingTo("50.0000");
        assertThat(r.upper()).isEqualByComparingTo("50.0000");
    }

    @Test
    @DisplayName("全 0 样本 → 0/0/0")
    void allZeroSample() {
        ForecastCalculator.Interval r = ForecastCalculator.calculate(bd("0", "0", "0"), 1, 90);
        assertThat(r.forecast()).isEqualByComparingTo("0");
        assertThat(r.lower()).isEqualByComparingTo("0");
        assertThat(r.upper()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("下界截断 0：[0,1] 99% → lower=0.0000, upper=1.7880")
    void lowerBoundClampedAtZero() {
        ForecastCalculator.Interval r = ForecastCalculator.calculate(bd("0", "1"), 1, 99);
        assertThat(r.forecast()).isEqualByComparingTo("0.5000");
        assertThat(r.lower()).isEqualByComparingTo("0.0000");
        assertThat(r.upper()).isEqualByComparingTo("1.7880");
    }

    @Test
    @DisplayName("z 值表：80→1.282 / 90→1.645 / 95→1.960 / 99→2.576；非法档抛 PARAM_INVALID")
    void confidenceTable() {
        assertThat(ForecastCalculator.zFor(80)).isEqualByComparingTo("1.282");
        assertThat(ForecastCalculator.zFor(90)).isEqualByComparingTo("1.645");
        assertThat(ForecastCalculator.zFor(95)).isEqualByComparingTo("1.960");
        assertThat(ForecastCalculator.zFor(99)).isEqualByComparingTo("2.576");

        assertThatThrownBy(() -> ForecastCalculator.zFor(85))
                .isInstanceOf(ForecastException.class)
                .satisfies(e -> assertThat(((ForecastException) e).getErrorCode())
                        .isEqualTo(ForecastErrorCode.PARAM_INVALID));
        assertThatThrownBy(() -> ForecastCalculator.calculate(bd("1"), 1, 50))
                .isInstanceOf(ForecastException.class)
                .satisfies(e -> assertThat(((ForecastException) e).getErrorCode())
                        .isEqualTo(ForecastErrorCode.PARAM_INVALID));
    }

    @Test
    @DisplayName("空样本 / horizon<1 → PARAM_INVALID；非法粒度 → PARAM_INVALID")
    void invalidInputs() {
        assertThatThrownBy(() -> ForecastCalculator.calculate(List.of(), 1, 90))
                .isInstanceOf(ForecastException.class)
                .satisfies(e -> assertThat(((ForecastException) e).getErrorCode())
                        .isEqualTo(ForecastErrorCode.PARAM_INVALID));
        assertThatThrownBy(() -> ForecastCalculator.calculate(bd("1"), 0, 90))
                .isInstanceOf(ForecastException.class);
        assertThatThrownBy(() -> ForecastCalculator.periodStart(LocalDate.of(2027, 1, 1), "YEAR"))
                .isInstanceOf(ForecastException.class)
                .satisfies(e -> assertThat(((ForecastException) e).getErrorCode())
                        .isEqualTo(ForecastErrorCode.PARAM_INVALID));
        assertThatThrownBy(() -> ForecastCalculator.periodStart(null, "DAY"))
                .isInstanceOf(ForecastException.class);
    }
}
