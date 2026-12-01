package com.lumen.quotation.service;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 价目匹配纯函数（EP-1 的核心规则）.
 *
 * <pre>
 * 协议价 &gt; 专属运价 &gt; 公开运价 &gt; 市场基准；同档 valid_from 新胜旧；
 * 命中一条后同 fee_type 的低优先级条目被抑制（去重冲抵）。
 * </pre>
 */
public final class RateMatcher {
    private RateMatcher() {}

    public static final String CONTRACT = "CONTRACT";
    public static final String CUSTOMER = "CUSTOMER";
    public static final String PUBLIC = "PUBLIC";
    public static final String MARKET = "MARKET";

    /** 数字越小优先级越高. */
    public static int priority(String rateSource) {
        if (rateSource == null) return 99;
        return switch (rateSource.toUpperCase()) {
            case CONTRACT -> 0;
            case CUSTOMER -> 1;
            case PUBLIC -> 2;
            case MARKET -> 3;
            default -> 99;
        };
    }

    /**
     * 按 feeType 去重选中候选行. 比较顺序：优先级 → validFrom 新 → 输入顺序早。
     * ETD 早于 validFrom 的行视为未生效，直接剔除。
     */
    public static List<FeeRule> match(QuoteContext context, List<FeeRule> candidates) {
        if (candidates == null || candidates.isEmpty()) return List.of();
        Map<String, FeeRule> winner = new LinkedHashMap<>();
        for (FeeRule rule : candidates) {
            if (rule == null || rule.feeType() == null) continue;
            if (context != null && context.etd() != null && rule.validFrom() != null
                && rule.validFrom().isAfter(context.etd())) {
                continue;
            }
            FeeRule existing = winner.get(rule.feeType());
            if (existing == null || better(rule, existing)) {
                winner.put(rule.feeType(), rule);
            }
        }
        return List.copyOf(winner.values());
    }

    private static boolean better(FeeRule candidate, FeeRule existing) {
        int pc = priority(candidate.rateSource());
        int pe = priority(existing.rateSource());
        if (pc != pe) return pc < pe;
        LocalDate dc = candidate.validFrom();
        LocalDate de = existing.validFrom();
        if (dc == null || de == null) {
            if (dc == de) return false;
            return dc != null;
        }
        return dc.isAfter(de);
    }
}
