package com.lumen.profit.service;

import com.lumen.profit.ProfitErrorCode;
import com.lumen.profit.ProfitException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 4.56 分润/分摊计算器单测（纯 JUnit，无 Spring）. */
@DisplayName("ProfitCalculator 计算器单测")
class ProfitCalculatorTest {

    private static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    private static void assertInvalid(Runnable r) {
        assertThatThrownBy(r::run)
                .isInstanceOf(ProfitException.class)
                .satisfies(e -> assertThat(((ProfitException) e).getErrorCode())
                        .isEqualTo(ProfitErrorCode.PARAM_INVALID));
    }

    @Test
    @DisplayName("等权分摊 100 / [1,1,1]：最大余数给首段 → 33.3334/33.3333/33.3333 且合计精确")
    void allocateEqualWeightsLargestRemainder() {
        List<BigDecimal> out = ProfitCalculator.allocate(d("100"),
                List.of(BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE));
        assertThat(out).hasSize(3);
        assertThat(out.get(0)).isEqualByComparingTo("33.3334");
        assertThat(out.get(1)).isEqualByComparingTo("33.3333");
        assertThat(out.get(2)).isEqualByComparingTo("33.3333");
        assertThat(out.stream().reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("100");
        out.forEach(x -> assertThat(x.scale()).isEqualTo(4));
    }

    @Test
    @DisplayName("异权分摊 100 / [1,2,3] → 16.6667/33.3333/50.0000")
    void allocateWeighted() {
        List<BigDecimal> out = ProfitCalculator.allocate(d("100"),
                List.of(BigDecimal.ONE, d("2"), d("3")));
        assertThat(out.get(0)).isEqualByComparingTo("16.6667");
        assertThat(out.get(1)).isEqualByComparingTo("33.3333");
        assertThat(out.get(2)).isEqualByComparingTo("50.0000");
    }

    @Test
    @DisplayName("小额分摊 0.0001 / [1,1,1] → 0.0001/0.0000/0.0000")
    void allocateTiny() {
        List<BigDecimal> out = ProfitCalculator.allocate(d("0.0001"),
                List.of(BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE));
        assertThat(out.get(0)).isEqualByComparingTo("0.0001");
        assertThat(out.get(1)).isEqualByComparingTo("0.0000");
        assertThat(out.get(2)).isEqualByComparingTo("0.0000");
    }

    @Test
    @DisplayName("0.0008 分 10 等份：8 个 0.0001 + 2 个 0，绝不出现负值")
    void allocateNeverNegative() {
        List<BigDecimal> weights = java.util.Collections.nCopies(10, BigDecimal.ONE);
        List<BigDecimal> out = ProfitCalculator.allocate(d("0.0008"), weights);
        assertThat(out).hasSize(10);
        long ones = out.stream().filter(x -> x.compareTo(d("0.0001")) == 0).count();
        long zeros = out.stream().filter(x -> x.signum() == 0).count();
        assertThat(ones).isEqualTo(8);
        assertThat(zeros).isEqualTo(2);
        assertThat(out.stream().reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("0.0008");
        out.forEach(x -> assertThat(x.signum()).isGreaterThanOrEqualTo(0));
    }

    @Test
    @DisplayName("allocate 非法输入（负总额/空权重/零权重）抛 PARAM_INVALID")
    void allocateRejectsInvalid() {
        assertInvalid(() -> ProfitCalculator.allocate(d("-1"), List.of(BigDecimal.ONE)));
        assertInvalid(() -> ProfitCalculator.allocate(d("1"), List.of()));
        assertInvalid(() -> ProfitCalculator.allocate(d("1"), List.of(BigDecimal.ONE, BigDecimal.ZERO)));
        assertInvalid(() -> ProfitCalculator.allocate(null, List.of(BigDecimal.ONE)));
        assertInvalid(() -> ProfitCalculator.allocate(d("1"), null));
    }

    @Test
    @DisplayName("ratio 6 位 HALF_UP，且最小值为 0.000001")
    void ratioRoundsAndClamps() {
        assertThat(ProfitCalculator.ratio(d("1"), d("3"))).isEqualByComparingTo("0.333333");
        assertThat(ProfitCalculator.ratio(d("2"), d("3"))).isEqualByComparingTo("0.666667");
        assertThat(ProfitCalculator.ratio(d("3"), d("3"))).isEqualByComparingTo("1.000000");
        assertThat(ProfitCalculator.ratio(d("0.0000001"), d("1"))).isEqualByComparingTo("0.000001");
        assertInvalid(() -> ProfitCalculator.ratio(BigDecimal.ZERO, d("1")));
        assertInvalid(() -> ProfitCalculator.ratio(d("1"), BigDecimal.ZERO));
    }

    @Test
    @DisplayName("marginPct：收入 0 → 0；正/负毛利率 4 位 HALF_UP")
    void marginPct() {
        assertThat(ProfitCalculator.marginPct(BigDecimal.ZERO, d("100"))).isEqualByComparingTo("0.0000");
        assertThat(ProfitCalculator.marginPct(d("1000"), d("200"))).isEqualByComparingTo("20.0000");
        assertThat(ProfitCalculator.marginPct(d("1000"), d("-50"))).isEqualByComparingTo("-5.0000");
        assertThat(ProfitCalculator.marginPct(d("3"), d("1"))).isEqualByComparingTo("33.3333");
    }

    @Test
    @DisplayName("shareAmount = base × rate（4 位 HALF_UP）；基数/比例非法抛 PARAM_INVALID")
    void shareAmount() {
        assertThat(ProfitCalculator.shareAmount(d("400.0000"), d("0.15"))).isEqualByComparingTo("60.0000");
        assertThat(ProfitCalculator.shareAmount(BigDecimal.ZERO, d("0.2"))).isEqualByComparingTo("0.0000");
        assertThat(ProfitCalculator.shareAmount(d("1"), d("0.333333"))).isEqualByComparingTo("0.3333");
        assertInvalid(() -> ProfitCalculator.shareAmount(d("-1"), d("0.1")));
        assertInvalid(() -> ProfitCalculator.shareAmount(d("100"), BigDecimal.ZERO));
        assertInvalid(() -> ProfitCalculator.shareAmount(d("100"), d("1.000001")));
    }

    @Test
    @DisplayName("权重规范化与 CUSTOM basis 编解码往返；非法格式抛 PARAM_INVALID")
    void weightsAndBasisEncoding() {
        assertThat(ProfitCalculator.normalizeWeight(d("0.6"))).isEqualByComparingTo("0.6000");
        assertInvalid(() -> ProfitCalculator.normalizeWeight(d("0.00001")));
        assertInvalid(() -> ProfitCalculator.normalizeWeight(null));

        Map<Long, BigDecimal> m = new LinkedHashMap<>();
        m.put(9002L, d("0.4"));
        m.put(9001L, d("0.6"));
        String encoded = ProfitCalculator.encodeBasis(m);
        assertThat(encoded).isEqualTo("9001=0.6000,9002=0.4000");
        Map<Long, BigDecimal> parsed = ProfitCalculator.parseBasis(encoded);
        assertThat(parsed.keySet()).containsExactly(9001L, 9002L);
        assertThat(parsed.get(9001L)).isEqualByComparingTo("0.6000");
        assertThat(parsed.get(9002L)).isEqualByComparingTo("0.4000");

        assertInvalid(() -> ProfitCalculator.encodeBasis(Map.of()));
        assertInvalid(() -> ProfitCalculator.parseBasis(null));
        assertInvalid(() -> ProfitCalculator.parseBasis("9001"));
        assertInvalid(() -> ProfitCalculator.parseBasis("9001=0.5,9001=0.5"));
        assertInvalid(() -> ProfitCalculator.parseBasis("9001=0"));
        assertInvalid(() -> ProfitCalculator.parseBasis("abc=1"));
    }
}
