package com.lumen.finance.rates;

import com.lumen.extension.outbox.EventBus;
import com.lumen.finance.entity.BillingExchangeRate;
import com.lumen.finance.event.FxRateChangedEvent;
import com.lumen.finance.mapper.BillingExchangeRateMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 汇率同步服务 (Iteration 4.3.2, PR2-T2.3).
 *
 * <p><b>职责</b>: 定时拉取 USD→CNY 汇率并持久化到 {@code t_exchange_rate}, 同时提供
 * 手动触发入口供 admin 端即时刷新.
 *
 * <p><b>cron 调度</b>: 每日 00:30 触发 {@link #syncDaily()}. 异常被吞掉 — log error 后
 * 不抛, 不阻塞其他 cron; 失败<b>只落在日志里, 不会发出任何告警/通知</b> ⇒ 没有人会被自动
 * 通知, 只能靠人主动查日志才发现.
 *
 * <p><b>@EnableScheduling</b>: 主代码里<b>只有一处</b> {@code @EnableScheduling} ——
 * {@code lumen-extension} 的 {@code OutboxAutoConfiguration}（它是全应用的调度开关）⇒
 * 任何模块的 {@code @Scheduled} 都由它开启, 本类不重复声明。
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class RateSyncService {

    private final RateProvider rateProvider;
    private final BillingExchangeRateMapper exchangeRateMapper;
    private final EventBus eventBus;

    /**
     * 每日 00:30 拉取 USD→CNY 汇率.
     *
     * <p>失败时只 log error（<b>没有告警, 也没有任何监控机制</b>）, 不阻塞其他 cron.
     */
    @Scheduled(cron = "0 30 0 * * ?")
    @Transactional
    public void syncDaily() {
        try {
            RateProvider.RateQuote quote = rateProvider.fetch("USD", "CNY", LocalDate.now());
            save(quote, "EXCHANGERATE_HOST");
            log.info("Rate synced: 1 USD = {} CNY (date={})", quote.rate(), quote.rateDate());
        } catch (Exception e) {
            log.error("Daily rate sync failed: {}", e.getMessage(), e);
            // 不抛, 不阻塞其他 cron; 这里只写日志, 不发任何告警 ⇒ 失败只能靠人查日志发现
        }
    }

    /**
     * 手动触发 (admin 入口).
     *
     * @return 拉取到的报价 (rate + rateDate + source)
     * @throws com.lumen.finance.exception.FinanceException 当远端拉取失败时抛出 (FinanceErrorCode.RATE_SYNC_FAILED)
     */
    @Transactional
    public RateProvider.RateQuote manualSync() {
        RateProvider.RateQuote quote = rateProvider.fetch("USD", "CNY", LocalDate.now());
        save(quote, "EXCHANGERATE_HOST");
        return quote;
    }

    /**
     * 将报价写入 {@code t_exchange_rate}. 公开以便测试验证构造字段, 也便于后续扩展
     * 多币种对时复用 (e.g. EUR→CNY).
     */
    @Transactional
    public void save(RateProvider.RateQuote quote, String source) {
        BillingExchangeRate record = BillingExchangeRate.builder()
            .fromCurrency("USD")
            .toCurrency("CNY")
            .rate(quote.rate())
            .rateDate(quote.rateDate())
            .source(source)
            .createdAt(LocalDateTime.now())
            .build();
        exchangeRateMapper.insert(record);
        eventBus.publish(new FxRateChangedEvent(0L, "USD", "CNY", quote.rate(), quote.rateDate()));
    }
}