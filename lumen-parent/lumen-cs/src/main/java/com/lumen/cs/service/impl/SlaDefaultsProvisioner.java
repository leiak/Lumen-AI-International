package com.lumen.cs.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.plugins.IgnoreStrategy;
import com.baomidou.mybatisplus.core.plugins.InterceptorIgnoreHelper;
import com.lumen.cs.entity.BusinessCalendar;
import com.lumen.cs.entity.Holiday;
import com.lumen.cs.entity.SlaConfig;
import com.lumen.cs.mapper.BusinessCalendarMapper;
import com.lumen.cs.mapper.HolidayMapper;
import com.lumen.cs.mapper.SlaConfigMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * SLA 默认配置补齐器（Iteration 4.11）.
 *
 * <p><b>为什么需要它</b>：默认 SLA 配置与工作日历都以 {@code tenant_id = 0} 种下
 * （{@code V24.2} / {@code V24.3}），而 {@code t_sla_config} / {@code t_business_calendar}
 * <b>不在</b> MP 租户拦截器的忽略名单里 ⇒ 任何租户都读不到 tenant 0 的那几行。
 * 4.2 spec 第 445 行依赖的 {@code TenantProvisioner} <b>在全仓不存在</b>，
 * 本仓也没有 {@code sys_tenant} 表与租户注册流程 ⇒ 默认配置从来没有被复制给任何租户。
 * ⇒ <b>空日历 ⇒ {@code SlaCalculator.businessMinutes} 恒为 0 ⇒ 永远不会超期。</b>
 *
 * <p><b>口径</b>：运行时<b>幂等</b>补齐 —— 目标租户<b>还没有自己的</b>行时才复制；
 * 租户已经配过的一律不动（租户自己的配置优先）。
 * 三张表<b>各自独立</b>判断：只有配置没有日历 ⇒ 只补日历，反之亦然。
 *
 * <p><b>为什么不写成迁移</b>：{@code lumen.cs.scan-tenants} 是可配置的 ⇒ 迁移只能硬编码租户 1；
 * provisioner 对<b>任何</b>被扫描的租户都成立，等价于 4.2 spec 第 445 行想要的效果。
 *
 * <p><b>跨租户读模板的手法（承重）</b>：用
 * {@link InterceptorIgnoreHelper#handle(IgnoreStrategy)} 把租户拦截器在<b>整个 ensureDefaults 方法体上</b>关掉，
 * 然后自己写死 {@code tenant_id = X} ⇒ 读到目标租户 / 模板租户的行。
 * 已核实 MP 3.5.7 的 {@code TenantLineInnerInterceptor.beforeQuery/beforePrepare} 开头就是
 * {@code InterceptorIgnoreHelper.willIgnoreTenantLine(ms.getId())} ⇒ 为 true 则整条语句跳过。
 * ⚠ 该策略存在 <b>ThreadLocal</b> 里 ⇒ 必须用 {@code finally} 清理。
 * ⚠ <b>必须整段关，而不是只关「读模板」那几条</b>：方法里还有「这个租户有没有自己的行」
 * 的判定查询，那些查询同样自己写死了 {@code tenant_id = X} ⇒ 若租户拦截器再注入一次
 * {@code tenant_id = <调用线程的上下文>} ⇒ 条件互相矛盾 ⇒ 永远零行 ⇒ 每轮都重复复制 ⇒ 撞 UNIQUE 键。
 */
@Slf4j
@Component
public class SlaDefaultsProvisioner {

    /** 默认模板所在租户（V24.2 / V24.3 的种子都落在 tenant_id = 0）。 */
    public static final long TEMPLATE_TENANT = 0L;

    private final SlaConfigMapper configMapper;
    private final BusinessCalendarMapper calendarMapper;
    private final HolidayMapper holidayMapper;
    private final TransactionTemplate tx;

    public SlaDefaultsProvisioner(SlaConfigMapper configMapper,
                                  BusinessCalendarMapper calendarMapper,
                                  HolidayMapper holidayMapper,
                                  PlatformTransactionManager txManager) {
        this.configMapper = configMapper;
        this.calendarMapper = calendarMapper;
        this.holidayMapper = holidayMapper;
        this.tx = new TransactionTemplate(txManager);
    }

    /**
     * 给租户补齐默认 SLA 配置 / 工作日历 / 节假日（各自独立，缺哪个补哪个）.
     *
     * <p>任何异常都只记 warn，<b>不</b>向上抛 —— 补齐失败不该让整轮扫描挂掉。
     *
     * <p><b>整个方法体都在「关掉租户拦截器」的窗口里</b>（见 {@link #ignoringTenantLine}）——
     * 这点是<b>承重</b>的：方法里的每个查询都自己写死了 {@code tenant_id = X}，
     * 若租户拦截器再注入一次 {@code tenant_id = <调用线程的上下文>}，
     * 「这个租户有没有自己的配置」就会变成 {@code tenant_id = X AND tenant_id = Y}
     * ⇒ 永远零行 ⇒ 每轮扫描都判定「没有配置」⇒ 重复复制 ⇒ 撞 UNIQUE 键
     * ⇒ 第二轮起补齐全部失败（只留一条 warn 日志）。
     */
    public void ensureDefaults(long tenantId) {
        if (tenantId == TEMPLATE_TENANT) {
            return;
        }
        ignoringTenantLine(() -> {
            try {
                if (!hasConfigs(tenantId)) {
                    copyConfigs(tenantId);
                }
            } catch (Exception e) {
                log.warn("Failed to provision SLA configs for tenant={} (扫描继续)", tenantId, e);
            }
            try {
                if (!hasCalendar(tenantId)) {
                    copyCalendar(tenantId);
                }
            } catch (Exception e) {
                log.warn("Failed to provision business calendar for tenant={} (扫描继续)", tenantId, e);
            }
            try {
                if (!hasHolidays(tenantId)) {
                    copyHolidays(tenantId);
                }
            } catch (Exception e) {
                log.warn("Failed to provision holidays for tenant={} (扫描继续)", tenantId, e);
            }
        });
    }

    // ================================================================
    // 「租户自己有没有」—— 显式写 tenant_id，不受上下文影响
    // ================================================================

    private boolean hasConfigs(long tenantId) {
        return count(() -> configMapper.selectCount(new LambdaQueryWrapper<SlaConfig>()
            .eq(SlaConfig::getTenantId, tenantId))) > 0;
    }

    private boolean hasCalendar(long tenantId) {
        return count(() -> calendarMapper.selectCount(new LambdaQueryWrapper<BusinessCalendar>()
            .eq(BusinessCalendar::getTenantId, tenantId))) > 0;
    }

    private boolean hasHolidays(long tenantId) {
        return count(() -> holidayMapper.selectCount(new LambdaQueryWrapper<Holiday>()
            .eq(Holiday::getTenantId, tenantId))) > 0;
    }

    /**
     * 取一次 count 结果.
     *
     * <p>⚠ 参数类型必须是 {@code Supplier<Long>} 而不是 {@code LongSupplier} ——
     * {@code LongSupplier.getAsLong()} 返回的是原始 {@code long}，
     * lambda 体里 {@code selectCount(...)} 返回的 {@code Long} 会先被<b>自动拆箱</b>，
     * 返回 null 时直接 NPE，null 判断根本走不到。
     */
    private long count(java.util.function.Supplier<Long> query) {
        Long n = query.get();
        return n == null ? 0L : n;
    }

    // ================================================================
    // 复制 —— 读模板（tenant 0）+ 写副本（目标租户）
    // ================================================================

    private void copyConfigs(long tenantId) {
        List<SlaConfig> templates = readTemplates(
            () -> configMapper.selectList(new LambdaQueryWrapper<SlaConfig>()
                .eq(SlaConfig::getTenantId, TEMPLATE_TENANT)));
        if (templates.isEmpty()) {
            log.debug("tenant 0 没有 SLA 配置模板, 跳过 tenant={}", tenantId);
            return;
        }
        tx.executeWithoutResult(status -> {
            for (SlaConfig t : templates) {
                SlaConfig copy = new SlaConfig();
                copy.setTenantId(tenantId);
                copy.setSeverity(t.getSeverity());
                copy.setLevel(t.getLevel());
                copy.setResponseMinutes(t.getResponseMinutes());
                copy.setResolveMinutes(t.getResolveMinutes());
                copy.setEscalateToLevel(t.getEscalateToLevel());
                configMapper.insert(copy);
            }
        });
        log.info("已为 tenant={} 复制 {} 条 SLA 配置模板", tenantId, templates.size());
    }

    private void copyCalendar(long tenantId) {
        List<BusinessCalendar> templates = readTemplates(
            () -> calendarMapper.selectList(new LambdaQueryWrapper<BusinessCalendar>()
                .eq(BusinessCalendar::getTenantId, TEMPLATE_TENANT)));
        if (templates.isEmpty()) {
            log.debug("tenant 0 没有工作日历模板, 跳过 tenant={}", tenantId);
            return;
        }
        tx.executeWithoutResult(status -> {
            for (BusinessCalendar t : templates) {
                BusinessCalendar copy = new BusinessCalendar();
                copy.setTenantId(tenantId);
                copy.setWeekday(t.getWeekday());
                copy.setStartTime(t.getStartTime());
                copy.setEndTime(t.getEndTime());
                calendarMapper.insert(copy);
            }
        });
        log.info("已为 tenant={} 复制 {} 条工作日历模板", tenantId, templates.size());
    }

    private void copyHolidays(long tenantId) {
        List<Holiday> templates = readTemplates(
            () -> holidayMapper.selectList(new LambdaQueryWrapper<Holiday>()
                .eq(Holiday::getTenantId, TEMPLATE_TENANT)));
        if (templates.isEmpty()) {
            // t_holiday 本来就没有模板行（V24.3 只种了日历）⇒ 正常情况就是空
            log.debug("tenant 0 没有节假日模板, 跳过 tenant={}", tenantId);
            return;
        }
        tx.executeWithoutResult(status -> {
            for (Holiday t : templates) {
                Holiday copy = new Holiday();
                copy.setTenantId(tenantId);
                copy.setHolidayDate(t.getHolidayDate());
                copy.setDescription(t.getDescription());
                holidayMapper.insert(copy);
            }
        });
        log.info("已为 tenant={} 复制 {} 条节假日模板", tenantId, templates.size());
    }

    /**
     * 在「租户拦截器关掉」的窗口里执行一段逻辑.
     *
     * <p>窗口内执行的 SQL <b>完全不受</b> MP 租户拦截器约束 ⇒ 我们自己写死的
     * {@code tenant_id = X} 就是唯一条件 ⇒ 既不依赖调用线程的 {@code TenantContext}，
     * 也不会被上下文「二次过滤」。
     *
     * <p>⚠ 策略存在 <b>ThreadLocal</b> 里 ⇒ 必须 {@code finally} 清理 ⇒ 调度线程复用时不能留脏。
     * ⚠ 本类里<b>只有</b> {@code ensureDefaults} 会开这个窗口 ⇒ 其余私有方法
     * （{@code hasXxx} / {@code copyXxx} / {@code readTemplates}）<b>不要</b>自己再开/关
     * （嵌套的 {@code handle} + 内层 {@code clearIgnoreStrategy} 会把外层的策略提前清掉）。
     */
    private void ignoringTenantLine(Runnable action) {
        InterceptorIgnoreHelper.handle(IgnoreStrategy.builder().tenantLine(true).build());
        try {
            action.run();
        } finally {
            InterceptorIgnoreHelper.clearIgnoreStrategy();
        }
    }

    /**
     * 读一批行（<b>必须在</b> {@link #ignoringTenantLine} 的窗口里调用）.
     */
    private <T> List<T> readTemplates(java.util.function.Supplier<List<T>> query) {
        List<T> rows = query.get();
        return rows == null ? List.of() : rows;
    }
}
