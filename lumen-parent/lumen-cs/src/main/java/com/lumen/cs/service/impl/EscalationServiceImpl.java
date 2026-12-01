package com.lumen.cs.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lumen.cs.calculator.SlaCalculator;
import com.lumen.cs.calculator.TenantCalendar;
import com.lumen.cs.dto.CalendarDtos;
import com.lumen.cs.dto.EscalationDtos.SlaEventDto;
import com.lumen.cs.dto.HolidayDtos;
import com.lumen.common.tenant.TenantContext;
import com.lumen.cs.entity.CsHandlerUser;
import com.lumen.cs.entity.SlaConfig;
import com.lumen.cs.entity.WmsDeliveryExceptionView;
import com.lumen.cs.exception.CsErrorCode;
import com.lumen.cs.exception.CsException;
import com.lumen.cs.mapper.SlaConfigMapper;
import com.lumen.cs.mapper.WmsDeliveryExceptionViewMapper;
import com.lumen.cs.service.BusinessCalendarService;
import com.lumen.cs.service.EscalationService;
import com.lumen.cs.service.HolidayService;
import com.lumen.cs.service.SlaEventService;
import com.lumen.dispatch.event.ExceptionEscalatedEvent;
import com.lumen.extension.outbox.EventBus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * SLA 升级扫描器实现 (Iteration 4.2 PR4).
 *
 * <p>核心算法 (per spec §5.2):
 * <ol>
 *   <li>每个 tenant 拉 {@link TenantCalendar} (日历 + 节假日)</li>
 *   <li>查 {@code wms_delivery_exception} 中 OPEN / INVESTIGATING 工单</li>
 *   <li>每条工单 (独立 transaction):
 *       <ul>
 *         <li>从 {@code t_sla_event} 找最近 L1_RESPONDED; 没有则取 {@code created_at}</li>
 *         <li>用 {@link SlaCalculator} 计算 {@code businessMinutes}</li>
 *         <li>查 {@code t_sla_config} 当前 (severity, level) 配置</li>
 *         <li>{@code businessMinutes > resolveMinutes} 且 {@code escalate_to_level != null}
 *             → 升级</li>
 *       </ul>
 *   </li>
 *   <li>写 {@code t_sla_event} (UNIQUE KEY 防并发) + 发 outbox
 *       {@link ExceptionEscalatedEvent} 通知 lumen-dispatch 更新 handler</li>
 * </ol>
 *
 * <p><b>Severity 派生:</b>
 * <pre>
 *   DAMAGE   → HIGH
 *   OVERTIME → MEDIUM
 *   REJECTED → MEDIUM
 *   ADDR_ERR → LOW
 * </pre>
 * 未映射类型抛 {@link CsErrorCode#SEVERITY_MAPPING_MISSING}.
 *
 * <p><b>Level 推断（4.11 → 4.12）:</b> 交给 {@link SlaLevelResolver} ——
 * {@code system_{tenantId}_{L2|L3}} 假名 → L2/L3；含 {@code cs_manager} → L3、
 * 含 {@code cs_supervisor} → L2（存量启发式）；真人用户名 → 按角色还原；其余 → L1.
 * 4.12 起再与该工单的<b>历史已达最高层</b>取大（{@code SlaEventService#getHighestLevel}），
 * 低阶客服接手不再让层级回落 ⇒ 升级链不会卡在 UNIQUE KEY 上。计时起点不变。
 *
 * <p><b>事务边界:</b> 每条工单的升级是独立事务 (用 {@link TransactionTemplate}
 * 包裹), 一条失败不影响其他. {@link EventBus#publish} 是
 * {@code @Transactional(MANDATORY)} — 必须有事务上下文.
 */
@Slf4j
@Service
public class EscalationServiceImpl implements EscalationService {

    /** SLA event type: 升级决策. */
    private static final String EVENT_TYPE_ESCALATED = "ESCALATED";

    private final SlaConfigMapper configMapper;
    private final WmsDeliveryExceptionViewMapper exceptionMapper;
    private final SlaCalculator calculator;
    private final BusinessCalendarService calendarService;
    private final HolidayService holidayService;
    private final SlaEventService slaEventService;
    private final EventBus eventBus;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate tx;
    /** 层级判定 + 目标处理人选人（4.11：职责从本类搬出）。 */
    private final SlaLevelResolver levelResolver;
    /** 默认 SLA 配置 / 工作日历补齐（4.11：租户 0 的模板 → 目标租户）。 */
    private final SlaDefaultsProvisioner provisioner;
    /**
     * 启用扫描的 tenant 列表. 默认 {@code [1L]} (dev 单租户), 生产环境由
     * {@code lumen.cs.scan-tenants} 配置注入 (PR5+ 接 sys_tenant 表后由
     * tenant registry bean 替换).
     */
    private final List<Long> scanTenants;

    public EscalationServiceImpl(SlaConfigMapper configMapper,
                                 WmsDeliveryExceptionViewMapper exceptionMapper,
                                 SlaCalculator calculator,
                                 BusinessCalendarService calendarService,
                                 HolidayService holidayService,
                                 SlaEventService slaEventService,
                                 EventBus eventBus,
                                 ObjectMapper objectMapper,
                                 PlatformTransactionManager txManager,
                                 SlaLevelResolver levelResolver,
                                 SlaDefaultsProvisioner provisioner,
                                 @org.springframework.beans.factory.annotation.Value(
                                     "${lumen.cs.scan-tenants:1}") String scanTenantsCsv) {
        this.configMapper = configMapper;
        this.exceptionMapper = exceptionMapper;
        this.calculator = calculator;
        this.calendarService = calendarService;
        this.holidayService = holidayService;
        this.slaEventService = slaEventService;
        this.eventBus = eventBus;
        this.objectMapper = objectMapper;
        this.tx = new TransactionTemplate(txManager);
        this.levelResolver = levelResolver;
        this.provisioner = provisioner;
        this.scanTenants = parseCsv(scanTenantsCsv);
    }

    private static List<Long> parseCsv(String csv) {
        if (csv == null || csv.isBlank()) return List.of(1L);
        List<Long> result = new ArrayList<>();
        for (String s : csv.split(",")) {
            String t = s.trim();
            if (!t.isEmpty()) result.add(Long.parseLong(t));
        }
        return result.isEmpty() ? List.of(1L) : result;
    }

    @Override
    public void scan() {
        for (Long tenantId : scanTenants) {
            try {
                scanTenant(tenantId);
            } catch (Exception e) {
                log.error("SLA scan failed for tenant {}", tenantId, e);
            }
        }
    }

    /**
     * 扫一个租户.
     *
     * <p><b>4.11 关键改动 1 —— TenantContext（承重）:</b> 调度线程的 ThreadLocal 是空的
     * ⇒ 本仓 {@code MybatisPlusConfig} 的 {@code TenantLineHandler} 在上下文为空时返回 0
     * ⇒ MP 的 {@code TenantLineInnerInterceptor} 会给所有 SQL <b>无条件</b>注入
     * {@code tenant_id = 0}
     * ⇒ 而 {@code findConfig(ex.getTenantId(), …)} / {@code calendarService.list(tenantId, …)}
     * 又显式按真实租户过滤 ⇒ 两条条件冲突（{@code tenant_id = 1 AND tenant_id = 0}）⇒ <b>永远零行</b>
     * ⇒ SLA 升级在生产上<b>根本不会触发</b>（不是「停在 L1」，是压根不升级）。
     * ⇒ 这里在扫描期间把上下文设成被扫租户，结束时<b>按「借了要还」处理</b>（见下）。
     *
     * <p><b>上下文语义是「借了要还」（4.11 修复）:</b> {@link #scan()} 是 <b>public</b> 方法，
     * 集成测试会在<b>持有</b> {@link TenantContext} 的情况下调用它 ⇒ 扫完如果无条件
     * {@code clear()}，就把<b>调用方</b>的上下文吃掉了 ⇒ 调用方随后的 SQL 被 MP 注入
     * {@code tenant_id = 0} ⇒ 读到 0 行。
     * ⇒ 这里的做法是 <b>save / restore</b>：进来先存下调用方的上下文，扫完原样还回去；
     * 调用方本来就没有（调度线程）⇒ 扫完必须清干净，不能留脏。
     *
     * <p><b>4.11 关键改动 2 —— 默认配置就位:</b> 租户还没有自己的 SLA 配置 / 工作日历时，
     * 先从 tenant 0 的模板补齐（<b>必须在 loadCalendar 之前</b> ⇒ 否则业务分钟恒 0 ⇒ 永不超期）。
     */
    private void scanTenant(long tenantId) {
        Long previous = TenantContext.get();
        TenantContext.set(tenantId);
        try {
            provisioner.ensureDefaults(tenantId);

            TenantCalendar cal = loadCalendar(tenantId);
            List<WmsDeliveryExceptionView> open = exceptionMapper.selectOpenByTenant(tenantId);
            if (open.isEmpty()) {
                return;
            }
            // 4.11: 该租户的 cs 处理人一次载入, 整轮扫描复用 (无 N+1)。
            //      放在「没有待处理工单」的早退之后 —— 它是 sys_user ⋈ sys_user_role ⋈ sys_role
            //      三表 join, 而「这轮没有 OPEN/INVESTIGATING 工单」是常态 ⇒ 空跑时不必查。
            List<CsHandlerUser> handlers = levelResolver.loadHandlers(tenantId);
            log.debug("SLA scan tenant={}: {} OPEN/INVESTIGATING exceptions", tenantId, open.size());
            for (WmsDeliveryExceptionView ex : open) {
                try {
                    tx.executeWithoutResult(status -> checkOne(cal, ex, handlers));
                } catch (Exception e) {
                    log.warn("Escalation check failed: exception={} type={}",
                        ex.getId(), ex.getType(), e);
                }
            }
        } finally {
            // 借了要还: 调度线程本来就没有 ⇒ clear; 调用方自己有 ⇒ 原样还回去
            if (previous == null) {
                TenantContext.clear();
            } else {
                TenantContext.set(previous);
            }
        }
    }

    private void checkOne(TenantCalendar cal, WmsDeliveryExceptionView ex, List<CsHandlerUser> handlers) {
        String severity;
        try {
            severity = deriveSeverity(ex.getType());
        } catch (CsException e) {
            log.warn("Severity mapping missing for type={} (exception={})",
                ex.getType(), ex.getId());
            return;
        }
        // 4.12: level 与「历史已达最高层」取大 —— 低阶客服接手已升级工单时不再回落 L1，
        // 否则 UNIQUE KEY 会抑制重复 ESCALATED，链永久卡死。
        String achievedLevel = slaEventService.getHighestLevel(ex.getTenantId(), ex.getId());
        String currentLevel = levelResolver.resolveLevel(ex.getHandler(), handlers, achievedLevel);
        SlaConfig config = findConfig(ex.getTenantId(), severity, currentLevel);
        if (config == null || config.getEscalateToLevel() == null) {
            // 没配 config 或已到 L3 (escalate_to_level=NULL) — 不升级
            return;
        }

        LocalDateTime start = resolveStart(ex);
        long elapsed = calculator.businessMinutes(cal, start, LocalDateTime.now());
        if (elapsed <= config.getResolveMinutes()) {
            // 还没超期
            return;
        }

        // 1. 写 t_sla_event (UNIQUE KEY 防并发). 仅在新插入时才发出 outbox —
        // 否则两个 scheduler pod 同时扫描同一异常会导致重复 outbox, 而
        // OutboxDispatcher 并未按 eventId 去重 (重复 handler 更新会触发).
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("businessMinutesElapsed", elapsed);
        payload.put("resolveTargetMinutes", config.getResolveMinutes());
        payload.put("fromLevel", currentLevel);
        payload.put("toLevel", config.getEscalateToLevel());
        String payloadJson;
        try {
            payloadJson = objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            // 4.11: 不再静默降级成 "{}" —— 抛出去让上层 (scanTenant 的 catch, 带异常对象)
            // 记进日志。事务回滚 ⇒ 不写 t_sla_event、不发 outbox ⇒ 不产生「payload 是 {}
            // 的假升级记录」; 下一轮扫描会重试。
            // 用非受检异常: checkOne 是在 TransactionCallback 的 lambda 里调的
            // (TransactionCallback.doInTransaction 只声明 throws TransactionException,
            //  是非受检的) ⇒ lambda 里**不能**抛受检异常 ⇒ 必须包一层。
            throw new IllegalStateException(
                "Failed to serialize SLA escalation payload for exception=" + ex.getId(), e);
        }
        Optional<SlaEventDto> inserted = slaEventService.record(
            ex.getTenantId(), ex.getId(), EVENT_TYPE_ESCALATED,
            currentLevel, severity, LocalDateTime.now(), payloadJson);
        if (inserted.isEmpty()) {
            // 别的 scheduler pod 已经写过同一 (exception, eventType, level) 行,
            // 跳过 outbox 发布, 避免下游 lumen-dispatch 收到重复 handler 更新.
            log.debug("Skip outbox publish: SLA event duplicate suppressed for exception={} type={} level={}",
                ex.getId(), EVENT_TYPE_ESCALATED, currentLevel);
            return;
        }

        // 2. 发 outbox ExceptionEscalatedEvent → lumen-dispatch 收到后更新 handler
        String newHandler = levelResolver.pickUserForLevel(
            ex.getTenantId(), config.getEscalateToLevel(), handlers);
        eventBus.publish(new ExceptionEscalatedEvent(
            ex.getTenantId(), ex.getId(),
            currentLevel, config.getEscalateToLevel(),
            severity, elapsed, newHandler
        ));
    }

    /**
     * type → severity 派生 (硬编码, 见 spec §3.5).
     */
    private String deriveSeverity(String type) {
        if (type == null) {
            throw new CsException(CsErrorCode.SEVERITY_MAPPING_MISSING, "null");
        }
        return switch (type) {
            case "DAMAGE" -> "HIGH";
            case "OVERTIME", "REJECTED" -> "MEDIUM";
            case "ADDR_ERR" -> "LOW";
            default -> throw new CsException(CsErrorCode.SEVERITY_MAPPING_MISSING, type);
        };
    }

    /**
     * SLA 计时起点: 最近一次 L1_RESPONDED (业务响应) 或工单创建时间 (未响应).
     */
    private LocalDateTime resolveStart(WmsDeliveryExceptionView ex) {
        SlaEventDto responded = slaEventService.getLatestResponse(ex.getTenantId(), ex.getId());
        return responded != null ? responded.occurredAt() : ex.getCreatedAt();
    }

    private SlaConfig findConfig(Long tenantId, String severity, String level) {
        return configMapper.selectOne(new LambdaQueryWrapper<SlaConfig>()
            .eq(SlaConfig::getTenantId, tenantId)
            .eq(SlaConfig::getSeverity, severity)
            .eq(SlaConfig::getLevel, level)
            .last("LIMIT 1"));
    }

    /**
     * 拼装 tenant 的 {@link TenantCalendar}: weekday -> [TimeRange], 节假日 set.
     * PR4 取所有记录 (size=200), 生产环境 tenant 通常 < 100 条.
     */
    private TenantCalendar loadCalendar(long tenantId) {
        Map<Integer, List<TenantCalendar.TimeRange>> weekdayRanges = new HashMap<>();
        try {
            List<CalendarDtos.GetResponse> calEntries = calendarService
                .list(tenantId, new CalendarDtos.ListRequest(1, 200))
                .items();
            for (CalendarDtos.GetResponse c : calEntries) {
                weekdayRanges.computeIfAbsent(c.weekday(), k -> new ArrayList<>())
                    .add(new TenantCalendar.TimeRange(c.startTime(), c.endTime()));
            }
        } catch (Exception e) {
            log.warn("Failed to load business calendar for tenant={}, fallback to empty", tenantId, e);
        }

        Set<LocalDate> holidays = Set.of();
        try {
            List<HolidayDtos.GetResponse> holEntries = holidayService
                .list(tenantId, new HolidayDtos.ListRequest(1, 200))
                .items();
            holidays = holEntries.stream()
                .map(HolidayDtos.GetResponse::holidayDate)
                .collect(Collectors.toSet());
        } catch (Exception e) {
            log.warn("Failed to load holidays for tenant={}, fallback to empty", tenantId, e);
        }
        return new TenantCalendar(weekdayRanges, holidays);
    }
}
