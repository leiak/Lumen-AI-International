package com.lumen.profit.service;

import com.lumen.profit.ProfitErrorCode;
import com.lumen.profit.ProfitException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 分润与成本分摊计算器（纯函数，4.56）.
 *
 * <p>口径：金额 4 位 HALF_UP；比率 6 位 HALF_UP；分摊采用最大余数法
 * （逐项 FLOOR 到 4 位，剩余 0.0001 单位按小数余数降序、并列按段序逐项 +0.0001），
 * 保证每项 ≥0 且 Σ 精确等于总额.
 */
public final class ProfitCalculator {

    public static final int SCALE = 4;
    public static final int RATIO_SCALE = 6;

    private static final BigDecimal UNIT = new BigDecimal("0.0001");
    private static final BigDecimal MIN_WEIGHT = new BigDecimal("0.0001");
    private static final BigDecimal MIN_RATIO = new BigDecimal("0.000001");
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal ONE = BigDecimal.ONE;

    private ProfitCalculator() {}

    /**
     * 按权重分摊总额（最大余数法），返回与 weights 等长的金额列表（scale=4），Σ=total.
     */
    public static List<BigDecimal> allocate(BigDecimal total, List<BigDecimal> weights) {
        if (total == null || total.signum() < 0) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "分摊总额不能为空或为负");
        }
        if (weights == null || weights.isEmpty()) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "分摊权重不能为空");
        }
        BigDecimal totalWeight = BigDecimal.ZERO;
        for (BigDecimal w : weights) {
            if (w == null || w.signum() <= 0) {
                throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "分摊权重必须为正");
            }
            totalWeight = totalWeight.add(w);
        }
        BigDecimal base = total.setScale(SCALE, RoundingMode.HALF_UP);
        int n = weights.size();
        BigDecimal[] floors = new BigDecimal[n];
        BigDecimal[] fracs = new BigDecimal[n];
        BigDecimal floorSum = BigDecimal.ZERO.setScale(SCALE, RoundingMode.HALF_UP);
        for (int i = 0; i < n; i++) {
            BigDecimal exact = base.multiply(weights.get(i)).divide(totalWeight, 16, RoundingMode.HALF_UP);
            BigDecimal fl = exact.setScale(SCALE, RoundingMode.FLOOR);
            floors[i] = fl;
            fracs[i] = exact.subtract(fl);
            floorSum = floorSum.add(fl);
        }
        BigDecimal remainder = base.subtract(floorSum);
        int units = remainder.movePointRight(SCALE).intValueExact();
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
        }
        Arrays.sort(order, (a, b) -> {
            int c = fracs[b].compareTo(fracs[a]);
            return c != 0 ? c : Integer.compare(a, b);
        });
        for (int k = 0; k < units; k++) {
            int idx = order[k];
            floors[idx] = floors[idx].add(UNIT);
        }
        return new ArrayList<>(Arrays.asList(floors));
    }

    /** 权重占比（6 位 HALF_UP，最小 0.000001 以满足 ratio>0 约束）. */
    public static BigDecimal ratio(BigDecimal weight, BigDecimal totalWeight) {
        if (weight == null || weight.signum() <= 0 || totalWeight == null || totalWeight.signum() <= 0) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "权重占比参数非法");
        }
        BigDecimal r = weight.divide(totalWeight, RATIO_SCALE, RoundingMode.HALF_UP);
        if (r.signum() == 0) {
            return MIN_RATIO;
        }
        if (r.compareTo(ONE) > 0) {
            return ONE.setScale(RATIO_SCALE, RoundingMode.HALF_UP);
        }
        return r;
    }

    /** 毛利率(%)：收入为 0 时为 0.0000；可为负. */
    public static BigDecimal marginPct(BigDecimal revenue, BigDecimal grossProfit) {
        if (grossProfit == null || revenue == null || revenue.signum() == 0) {
            return BigDecimal.ZERO.setScale(SCALE, RoundingMode.HALF_UP);
        }
        return grossProfit.multiply(HUNDRED).divide(revenue, SCALE, RoundingMode.HALF_UP);
    }

    /** 分润金额 = base × rate（4 位 HALF_UP）；base ≥ 0、0 < rate ≤ 1. */
    public static BigDecimal shareAmount(BigDecimal base, BigDecimal rate) {
        if (base == null || base.signum() < 0 || rate == null
                || rate.signum() <= 0 || rate.compareTo(ONE) > 0) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "分润基数或比例非法");
        }
        return base.multiply(rate).setScale(SCALE, RoundingMode.HALF_UP);
    }

    /** 权重合法性：非空且 ≥ 0.0001（规范化到 4 位）. */
    public static BigDecimal normalizeWeight(BigDecimal weight) {
        if (weight == null || weight.compareTo(MIN_WEIGHT) < 0) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "分摊权重必须 ≥ 0.0001");
        }
        return weight.setScale(SCALE, RoundingMode.HALF_UP);
    }

    /** 编码自定义权重为 "segmentId=weight,..."（按 segmentId 升序）. */
    public static String encodeBasis(Map<Long, BigDecimal> weights) {
        if (weights == null || weights.isEmpty()) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "自定义分摊权重不能为空");
        }
        TreeMap<Long, BigDecimal> sorted = new TreeMap<>();
        for (Map.Entry<Long, BigDecimal> e : weights.entrySet()) {
            if (e.getKey() == null || e.getKey() <= 0) {
                throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "分摊段 ID 非法");
            }
            sorted.put(e.getKey(), normalizeWeight(e.getValue()));
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Long, BigDecimal> e : sorted.entrySet()) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(e.getKey()).append('=').append(e.getValue().toPlainString());
        }
        return sb.toString();
    }

    /** 解析 "segmentId=weight,..." → LinkedHashMap（按文本顺序）. */
    public static Map<Long, BigDecimal> parseBasis(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "自定义分摊权重为空");
        }
        Map<Long, BigDecimal> out = new LinkedHashMap<>();
        for (String token : raw.split(",")) {
            String t = token.trim();
            int eq = t.indexOf('=');
            if (eq <= 0 || eq == t.length() - 1) {
                throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "自定义分摊权重格式非法");
            }
            long segmentId;
            BigDecimal weight;
            try {
                segmentId = Long.parseLong(t.substring(0, eq).trim());
                weight = new BigDecimal(t.substring(eq + 1).trim());
            } catch (NumberFormatException e) {
                throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "自定义分摊权重格式非法");
            }
            if (segmentId <= 0) {
                throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "分摊段 ID 非法");
            }
            if (out.containsKey(segmentId)) {
                throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "分摊段重复: " + segmentId);
            }
            out.put(segmentId, normalizeWeight(weight));
        }
        return out;
    }
}
