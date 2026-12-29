package com.lumen.forecast.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lumen.common.api.PageResult;
import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.EventBus;
import com.lumen.forecast.ForecastConstants;
import com.lumen.forecast.ForecastErrorCode;
import com.lumen.forecast.ForecastException;
import com.lumen.forecast.dto.ForecastDtos;
import com.lumen.forecast.entity.ForecastItem;
import com.lumen.forecast.entity.ForecastOrderRow;
import com.lumen.forecast.entity.ForecastRun;
import com.lumen.forecast.event.ForecastEvent;
import com.lumen.forecast.mapper.ForecastItemMapper;
import com.lumen.forecast.mapper.ForecastOrderViewMapper;
import com.lumen.forecast.mapper.ForecastRunMapper;
import com.lumen.forecast.service.ForecastCalculator;
import com.lumen.forecast.service.ForecastRunService;
import com.lumen.numbering.service.NumberGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 预测批次服务实现（4.55）.
 *
 * <p>口径：数据源 {code t_order}（未取消/作废、按 created_at 归期、货量=total_weight_kg）；
 * 简单移动平均 + 总体标准差 × z 置信区间；阈值预警与偏差校准按 spec §5.3/§5.4.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ForecastRunServiceImpl implements ForecastRunService {

    private final ForecastRunMapper runMapper;
    private final ForecastItemMapper itemMapper;
    private final ForecastOrderViewMapper orderViewMapper;
    private final NumberGenerator numberGenerator;
    private final EventBus eventBus;

    @Override
    public PageResult<ForecastDtos.RunVO> page(long pageNum, long pageSize, String status,
                                               String dimensionType, String keyword) {
        Page<ForecastRun> p = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<ForecastRun> qw = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            qw.like(ForecastRun::getRunNo, keyword);
        }
        if (status != null && !status.isBlank()) {
            qw.eq(ForecastRun::getStatus, status);
        }
        if (dimensionType != null && !dimensionType.isBlank()) {
            qw.eq(ForecastRun::getDimensionType, dimensionType);
        }
        qw.orderByDesc(ForecastRun::getId);
        Page<ForecastRun> res = runMapper.selectPage(p, qw);
        List<ForecastDtos.RunVO> vos = res.getRecords().stream()
                .map(r -> toVO(r, null))
                .toList();
        return PageResult.of(vos, res.getTotal(), pageNum, pageSize);
    }

    @Override
    public ForecastDtos.RunVO getDetail(Long id) {
        ForecastRun run = requireRun(id);
        List<ForecastItem> items = itemMapper.selectList(new LambdaQueryWrapper<ForecastItem>()
                .eq(ForecastItem::getRunId, id)
                .orderByAsc(ForecastItem::getPeriodIndex));
        return toVO(run, items);
    }

    @Override
    @Transactional
    public ForecastDtos.RunVO create(ForecastDtos.CreateRunRequest req) {
        if (req == null) {
            throw new ForecastException(ForecastErrorCode.PARAM_INVALID, "请求体不能为空");
        }
        String dimensionKey = resolveDimensionKey(req.getDimensionType(), req.getDimensionKey());
        String granularity = req.getGranularity();
        if (!ForecastConstants.GRAN_DAY.equals(granularity)
                && !ForecastConstants.GRAN_WEEK.equals(granularity)
                && !ForecastConstants.GRAN_MONTH.equals(granularity)) {
            throw new ForecastException(ForecastErrorCode.PARAM_INVALID, "不支持的预测粒度: " + granularity);
        }
        ForecastCalculator.zFor(req.getConfidencePct());
        if (req.getLookbackPeriods() == null || req.getLookbackPeriods() < 1) {
            throw new ForecastException(ForecastErrorCode.PARAM_INVALID, "历史期数必须 >= 1");
        }
        if (req.getHorizonPeriods() == null || req.getHorizonPeriods() < 1) {
            throw new ForecastException(ForecastErrorCode.PARAM_INVALID, "预测期数必须 >= 1");
        }
        if (req.getAlertThreshold() != null && req.getAlertThreshold().signum() < 0) {
            throw new ForecastException(ForecastErrorCode.PARAM_INVALID, "预警阈值不能为负");
        }

        ForecastRun run = new ForecastRun();
        run.setTenantId(TenantContext.require());
        run.setRunNo(numberGenerator.generate(ForecastConstants.NO_RUN));
        run.setForecastType(ForecastConstants.TYPE_VOLUME);
        run.setDimensionType(req.getDimensionType());
        run.setDimensionKey(dimensionKey);
        run.setGranularity(granularity);
        run.setLookbackPeriods(req.getLookbackPeriods());
        run.setHorizonPeriods(req.getHorizonPeriods());
        run.setConfidencePct(req.getConfidencePct());
        run.setAlertThreshold(req.getAlertThreshold());
        run.setAsOfDate(req.getAsOfDate() == null ? LocalDate.now() : req.getAsOfDate());
        run.setStatus(ForecastConstants.RUN_PENDING);
        run.setRemark(req.getRemark());
        runMapper.insert(run);
        return toVO(run, List.of());
    }

    @Override
    @Transactional
    public ForecastDtos.RunVO execute(Long id) {
        ForecastRun run = requireRun(id);
        requireStatus(run, ForecastConstants.RUN_PENDING);

        run.setStatus(ForecastConstants.RUN_RUNNING);
        run.setStartedAt(LocalDateTime.now());
        runMapper.updateById(run);

        try {
            String granularity = run.getGranularity();
            LocalDate base = ForecastCalculator.periodStart(run.getAsOfDate(), granularity);
            int lookback = run.getLookbackPeriods();
            int horizon = run.getHorizonPeriods();
            LocalDate firstHistoryStart = ForecastCalculator.plusPeriods(base, granularity, -lookback);
            LocalDateTime from = firstHistoryStart.atStartOfDay();
            LocalDateTime to = base.atStartOfDay();

            List<ForecastOrderRow> orders = orderViewMapper.selectOrders(run.getTenantId(), from, to);
            List<BigDecimal> history = historySeries(orders, run, base, lookback);
            ForecastCalculator.Interval interval =
                    ForecastCalculator.calculate(history, horizon, run.getConfidencePct());

            List<ForecastItem> items = new ArrayList<>();
            BigDecimal totalForecastQty = BigDecimal.ZERO;
            int alertCount = 0;
            BigDecimal threshold = run.getAlertThreshold();
            for (int j = 1; j <= horizon; j++) {
                LocalDate periodStart = ForecastCalculator.plusPeriods(base, granularity, j - 1);
                LocalDate periodEnd = ForecastCalculator.periodEnd(periodStart, granularity);
                boolean alert = threshold != null && interval.forecast().compareTo(threshold) > 0;

                ForecastItem item = new ForecastItem();
                item.setTenantId(run.getTenantId());
                item.setRunId(run.getId());
                item.setPeriodIndex(j);
                item.setPeriodStart(periodStart);
                item.setPeriodEnd(periodEnd);
                item.setForecastQty(interval.forecast());
                item.setLowerBound(interval.lower());
                item.setUpperBound(interval.upper());
                item.setAlertFlag(alert ? 1 : 0);
                itemMapper.insert(item);
                items.add(item);

                totalForecastQty = totalForecastQty.add(interval.forecast());
                if (alert) {
                    alertCount++;
                }
            }

            run.setStatus(ForecastConstants.RUN_COMPLETED);
            run.setCompletedAt(LocalDateTime.now());
            runMapper.updateById(run);

            eventBus.publish(ForecastEvent.completed(run.getTenantId(), run.getId(),
                    items.size(), alertCount, totalForecastQty));
            if (alertCount > 0) {
                eventBus.publish(ForecastEvent.demandAlert(run.getTenantId(), run.getId(),
                        alertCount, interval.forecast(), threshold));
            }
            return toVO(run, items);
        } catch (RuntimeException e) {
            log.warn("forecast run {} failed: {}", id, e.getMessage());
            try {
                itemMapper.delete(new LambdaQueryWrapper<ForecastItem>().eq(ForecastItem::getRunId, id));
            } catch (RuntimeException cleanup) {
                log.warn("cleanup forecast items for run {} failed: {}", id, cleanup.getMessage());
            }
            String reason = e.getMessage() == null || e.getMessage().isBlank()
                    ? e.getClass().getSimpleName() : e.getMessage();
            if (reason.length() > 255) {
                reason = reason.substring(0, 255);
            }
            run.setStatus(ForecastConstants.RUN_FAILED);
            run.setFailReason(reason);
            run.setCompletedAt(LocalDateTime.now());
            runMapper.updateById(run);
            eventBus.publish(ForecastEvent.failed(run.getTenantId(), run.getId(), reason));
            return toVO(run, List.of());
        }
    }

    @Override
    @Transactional
    public ForecastDtos.RunVO recalibrate(Long id) {
        ForecastRun run = requireRun(id);
        requireStatus(run, ForecastConstants.RUN_COMPLETED);

        List<ForecastItem> items = itemMapper.selectList(new LambdaQueryWrapper<ForecastItem>()
                .eq(ForecastItem::getRunId, id)
                .orderByAsc(ForecastItem::getPeriodIndex));
        if (items.isEmpty()) {
            throw new ForecastException(ForecastErrorCode.RUN_STATE_INVALID, "预测批次无明细，不可校准");
        }
        LocalDate firstStart = items.get(0).getPeriodStart();
        LocalDate lastEnd = items.get(items.size() - 1).getPeriodEnd();
        List<ForecastOrderRow> orders = orderViewMapper.selectOrders(run.getTenantId(),
                firstStart.atStartOfDay(), lastEnd.plusDays(1).atStartOfDay());

        BigDecimal[] actuals = new BigDecimal[items.size()];
        for (int i = 0; i < items.size(); i++) {
            actuals[i] = BigDecimal.ZERO;
        }
        for (ForecastOrderRow row : orders) {
            if (!matchesDimension(run, row) || row.getCreatedAt() == null) {
                continue;
            }
            LocalDate d = row.getCreatedAt().toLocalDate();
            for (int i = 0; i < items.size(); i++) {
                ForecastItem it = items.get(i);
                if (!d.isBefore(it.getPeriodStart()) && !d.isAfter(it.getPeriodEnd())) {
                    actuals[i] = actuals[i].add(weight(row));
                    break;
                }
            }
        }

        boolean anyActual = false;
        for (BigDecimal a : actuals) {
            if (a.signum() > 0) {
                anyActual = true;
                break;
            }
        }
        if (!anyActual) {
            throw new ForecastException(ForecastErrorCode.RUN_NO_ACTUAL);
        }

        BigDecimal pctSum = BigDecimal.ZERO;
        int pctCount = 0;
        for (int i = 0; i < items.size(); i++) {
            ForecastItem it = items.get(i);
            BigDecimal actual = actuals[i].setScale(ForecastCalculator.SCALE, RoundingMode.HALF_UP);
            BigDecimal absError = actual.subtract(it.getForecastQty()).abs()
                    .setScale(ForecastCalculator.SCALE, RoundingMode.HALF_UP);
            it.setActualQty(actual);
            it.setAbsError(absError);
            itemMapper.updateById(it);
            if (actual.signum() > 0) {
                pctSum = pctSum.add(absError.multiply(BigDecimal.valueOf(100))
                        .divide(actual, 10, RoundingMode.HALF_UP));
                pctCount++;
            }
        }
        BigDecimal mape = pctSum.divide(BigDecimal.valueOf(pctCount), ForecastCalculator.SCALE,
                RoundingMode.HALF_UP);

        run.setMape(mape);
        run.setStatus(ForecastConstants.RUN_RECALIBRATED);
        run.setRecalibratedAt(LocalDateTime.now());
        runMapper.updateById(run);
        eventBus.publish(ForecastEvent.recalibrated(run.getTenantId(), run.getId(), items.size(), mape));
        return toVO(run, items);
    }

    // ------------------------------------------------------------------ helpers

    private ForecastRun requireRun(Long id) {
        if (id == null) {
            throw new ForecastException(ForecastErrorCode.RUN_NOT_FOUND);
        }
        ForecastRun run = runMapper.selectById(id);
        if (run == null) {
            throw new ForecastException(ForecastErrorCode.RUN_NOT_FOUND);
        }
        return run;
    }

    private static void requireStatus(ForecastRun run, String expected) {
        if (!expected.equals(run.getStatus())) {
            throw new ForecastException(ForecastErrorCode.RUN_STATE_INVALID,
                    "预测批次当前状态 " + run.getStatus() + " 不允许该操作");
        }
    }

    /** 校验维度类型并返回规范化后的维度 key（GLOBAL 恒为 null）. */
    private static String resolveDimensionKey(String type, String key) {
        if (ForecastConstants.DIM_GLOBAL.equals(type)) {
            return null;
        }
        if (ForecastConstants.DIM_CUSTOMER.equals(type)) {
            Long customerId = parsePositiveLong(key);
            if (customerId == null) {
                throw new ForecastException(ForecastErrorCode.DIMENSION_INVALID,
                        "CUSTOMER 维度需要正整数客户 ID");
            }
            return String.valueOf(customerId);
        }
        if (ForecastConstants.DIM_ROUTE.equals(type)) {
            if (key == null) {
                throw new ForecastException(ForecastErrorCode.DIMENSION_INVALID,
                        "ROUTE 维度需要 originPortId-destPortId");
            }
            String[] parts = key.trim().split("-");
            if (parts.length != 2) {
                throw new ForecastException(ForecastErrorCode.DIMENSION_INVALID,
                        "ROUTE 维度需要 originPortId-destPortId");
            }
            Long origin = parsePositiveLong(parts[0]);
            Long dest = parsePositiveLong(parts[1]);
            if (origin == null || dest == null) {
                throw new ForecastException(ForecastErrorCode.DIMENSION_INVALID,
                        "ROUTE 维度需要 originPortId-destPortId");
            }
            return origin + "-" + dest;
        }
        throw new ForecastException(ForecastErrorCode.DIMENSION_INVALID, "不支持的预测维度: " + type);
    }

    private static Long parsePositiveLong(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.isEmpty() || !s.chars().allMatch(Character::isDigit)) {
            return null;
        }
        try {
            long v = Long.parseLong(s);
            return v > 0 ? v : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 历史各期货量（升序，缺失期补 0）. */
    private static List<BigDecimal> historySeries(List<ForecastOrderRow> orders, ForecastRun run,
                                                  LocalDate base, int lookback) {
        BigDecimal[] buckets = new BigDecimal[lookback];
        for (int i = 0; i < lookback; i++) {
            buckets[i] = BigDecimal.ZERO;
        }
        for (ForecastOrderRow row : orders) {
            if (!matchesDimension(run, row) || row.getCreatedAt() == null) {
                continue;
            }
            LocalDate d = row.getCreatedAt().toLocalDate();
            for (int k = 1; k <= lookback; k++) {
                LocalDate ps = ForecastCalculator.plusPeriods(base, run.getGranularity(), -k);
                LocalDate pe = ForecastCalculator.periodEnd(ps, run.getGranularity());
                if (!d.isBefore(ps) && !d.isAfter(pe)) {
                    buckets[lookback - k] = buckets[lookback - k].add(weight(row));
                    break;
                }
            }
        }
        List<BigDecimal> out = new ArrayList<>(lookback);
        for (BigDecimal b : buckets) {
            out.add(b);
        }
        return out;
    }

    private static boolean matchesDimension(ForecastRun run, ForecastOrderRow row) {
        String type = run.getDimensionType();
        if (ForecastConstants.DIM_GLOBAL.equals(type)) {
            return true;
        }
        String key = run.getDimensionKey();
        if (key == null) {
            return false;
        }
        if (ForecastConstants.DIM_CUSTOMER.equals(type)) {
            return key.equals(String.valueOf(row.getCustomerId()));
        }
        if (ForecastConstants.DIM_ROUTE.equals(type)) {
            String[] parts = key.split("-");
            if (parts.length != 2) {
                return false;
            }
            return parts[0].equals(String.valueOf(row.getOriginPortId()))
                    && parts[1].equals(String.valueOf(row.getDestPortId()));
        }
        return false;
    }

    private static BigDecimal weight(ForecastOrderRow row) {
        return row.getTotalWeightKg() == null ? BigDecimal.ZERO : row.getTotalWeightKg();
    }

    private static ForecastDtos.RunVO toVO(ForecastRun run, List<ForecastItem> items) {
        ForecastDtos.RunVO vo = new ForecastDtos.RunVO();
        BeanUtils.copyProperties(run, vo);
        if (items != null) {
            vo.setItems(items.stream().map(ForecastRunServiceImpl::toItemVO).toList());
        }
        return vo;
    }

    private static ForecastDtos.ItemVO toItemVO(ForecastItem item) {
        ForecastDtos.ItemVO vo = new ForecastDtos.ItemVO();
        BeanUtils.copyProperties(item, vo);
        vo.setAlertFlag(item.getAlertFlag() != null && item.getAlertFlag() == 1);
        return vo;
    }
}
