package com.lumen.forecast.service;

import com.lumen.forecast.ForecastConstants;
import com.lumen.forecast.ForecastErrorCode;
import com.lumen.forecast.ForecastException;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Map;

/**
 * 货量预测计算器（4.55）：简单移动平均 + 总体标准差 × z 置信区间 + 期间对齐工具.
 *
 * <p>纯静态、无外部依赖，便于单测锁定数值口径：
 * <ul>
 *   <li>{@code mean = Σh / n}（内部 10 位小数 HALF_UP）</li>
 *   <li>{@code σ = sqrt(Σ(h-mean)² / n)}（总体标准差；16 位有效数字）</li>
 *   <li>{@code forecast = mean}、{@code lower = max(0, mean - zσ)}、{@code upper = mean + zσ}</li>
 *   <li>输出 4 位小数 HALF_UP，并保证 {@code lower ≤ forecast ≤ upper}</li>
 * </ul>
 */
public final class ForecastCalculator {

    private ForecastCalculator() {}

    /** 输出精度. */
    public static final int SCALE = 4;

    private static final MathContext SQRT_CTX = new MathContext(16, RoundingMode.HALF_UP);

    private static final Map<Integer, BigDecimal> Z_BY_CONFIDENCE = Map.of(
            80, new BigDecimal("1.282"),
            90, new BigDecimal("1.645"),
            95, new BigDecimal("1.960"),
            99, new BigDecimal("2.576")
    );

    /** 单期预测结果（点预测 + 置信区间）. */
    public record Interval(BigDecimal forecast, BigDecimal lower, BigDecimal upper) {}

    /** 置信档 → z 值；非法档抛 {@code PARAM_INVALID}. */
    public static BigDecimal zFor(Integer confidencePct) {
        BigDecimal z = confidencePct == null ? null : Z_BY_CONFIDENCE.get(confidencePct);
        if (z == null) {
            throw new ForecastException(ForecastErrorCode.PARAM_INVALID,
                    "置信档仅支持 80/90/95/99, 收到: " + confidencePct);
        }
        return z;
    }

    /**
     * 按历史样本计算每期预测值与区间（各预测期相同）.
     *
     * @param history        历史各期货量（按时间升序；缺失期由调用方补 0），非空
     * @param horizon        预测期数（>= 1）
     * @param confidencePct  置信档（80/90/95/99）
     */
    public static Interval calculate(List<BigDecimal> history, int horizon, Integer confidencePct) {
        if (history == null || history.isEmpty()) {
            throw new ForecastException(ForecastErrorCode.PARAM_INVALID, "历史样本不能为空");
        }
        if (horizon < 1) {
            throw new ForecastException(ForecastErrorCode.PARAM_INVALID, "预测期数必须 >= 1");
        }
        BigDecimal z = zFor(confidencePct);
        int n = history.size();

        BigDecimal sum = BigDecimal.ZERO;
        for (BigDecimal h : history) {
            sum = sum.add(h == null ? BigDecimal.ZERO : h);
        }
        BigDecimal mean = sum.divide(BigDecimal.valueOf(n), 10, RoundingMode.HALF_UP);

        BigDecimal sq = BigDecimal.ZERO;
        for (BigDecimal h0 : history) {
            BigDecimal h = h0 == null ? BigDecimal.ZERO : h0;
            BigDecimal d = h.subtract(mean);
            sq = sq.add(d.multiply(d));
        }
        BigDecimal variance = sq.divide(BigDecimal.valueOf(n), 10, RoundingMode.HALF_UP);
        BigDecimal std = variance.signum() <= 0 ? BigDecimal.ZERO : variance.sqrt(SQRT_CTX);

        BigDecimal half = z.multiply(std);
        BigDecimal forecast = mean.setScale(SCALE, RoundingMode.HALF_UP);
        BigDecimal lower = mean.subtract(half).max(BigDecimal.ZERO).setScale(SCALE, RoundingMode.HALF_UP);
        BigDecimal upper = mean.add(half).setScale(SCALE, RoundingMode.HALF_UP);
        if (lower.compareTo(forecast) > 0) {
            lower = forecast;
        }
        if (upper.compareTo(forecast) < 0) {
            upper = forecast;
        }
        return new Interval(forecast, lower, upper);
    }

    /** 所在期间的首日（DAY=当日；WEEK=周一；MONTH=月初）. */
    public static LocalDate periodStart(LocalDate asOf, String granularity) {
        if (asOf == null) {
            throw new ForecastException(ForecastErrorCode.PARAM_INVALID, "基准日不能为空");
        }
        return switch (granularity == null ? "" : granularity) {
            case ForecastConstants.GRAN_DAY -> asOf;
            case ForecastConstants.GRAN_WEEK -> asOf.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case ForecastConstants.GRAN_MONTH -> asOf.withDayOfMonth(1);
            default -> throw new ForecastException(ForecastErrorCode.PARAM_INVALID,
                    "不支持的预测粒度: " + granularity);
        };
    }

    /** 期间末日（含；DAY=当日；WEEK=周日；MONTH=月末）. */
    public static LocalDate periodEnd(LocalDate start, String granularity) {
        return switch (granularity == null ? "" : granularity) {
            case ForecastConstants.GRAN_DAY -> start;
            case ForecastConstants.GRAN_WEEK -> start.plusDays(6);
            case ForecastConstants.GRAN_MONTH -> start.plusMonths(1).minusDays(1);
            default -> throw new ForecastException(ForecastErrorCode.PARAM_INVALID,
                    "不支持的预测粒度: " + granularity);
        };
    }

    /** 期间起始日平移 delta 期. */
    public static LocalDate plusPeriods(LocalDate start, String granularity, int delta) {
        return switch (granularity == null ? "" : granularity) {
            case ForecastConstants.GRAN_DAY -> start.plusDays(delta);
            case ForecastConstants.GRAN_WEEK -> start.plusWeeks(delta);
            case ForecastConstants.GRAN_MONTH -> start.plusMonths(delta);
            default -> throw new ForecastException(ForecastErrorCode.PARAM_INVALID,
                    "不支持的预测粒度: " + granularity);
        };
    }
}
