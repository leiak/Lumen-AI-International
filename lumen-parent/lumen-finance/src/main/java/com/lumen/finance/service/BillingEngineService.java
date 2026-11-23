package com.lumen.finance.service;

import com.lumen.finance.dto.BillingEventDto;
import com.lumen.finance.dto.EstimateResult;
import com.lumen.finance.entity.BillingAccrual;
import com.lumen.finance.exception.FinanceErrorCode;

import java.util.Map;

/**
 * 计费引擎服务接口 (Iteration 4.3.1, PR3-T3.2; 4.5B.1 PR1-T1.5 加 estimate).
 *
 * <p>试算主入口: 给定业务事件 DTO, 匹配规则 + Aviator 求值 + aggregate 写 accrual.
 * 由 {@link com.lumen.finance.listener.BusinessEventListener} 调用 ——
 * 4.9 起由 {@code OutboxDispatcher} 在 {@code outboxExecutor} 线程 + 独立事务里
 * 调用（listener 本身<b>不再</b>带 {@code @Async}）。
 * <p>（另一条调用路径: {@link #estimateAndAccrue} 内部也调 {@code accrue} —— 那是门户
 * 同步估价那条路，<b>没有</b> outbox 重试，异常被 {@code estimateAndAccrue} 吞掉。）
 *
 * <p>幂等保证:
 * <ul>
 *   <li>{@code t_billing_event_log} UNIQUE (tenant_id, source_event_id, deleted) — 重复事件直接返回 null</li>
 *   <li>{@code t_billing_accrual}  UNIQUE (tenant_id, source_event_id, business_type, deleted) — 重复 accrual 兜底</li>
 * </ul>
 *
 * <p>异常分类:
 * <ul>
 *   <li>无 active rule → log NO_RULE, return null (静默跳过)</li>
 *   <li>有 rule 但无 items → log NO_RULE, return null (静默跳过)</li>
 *   <li>有 rule + items 但求值失败 → log FAILED + <b>尽力</b>写 OPEN_FAILED accrual(写库失败只记 log.error, <b>不顶掉</b>异常 —— 见 A3)+ 抛 {@code FinanceException(EXPRESSION_INVALID)}</li>
 *   <li>重复事件 (DuplicateKey) → 静默 return null</li>
 * </ul>
 */
public interface BillingEngineService {

    /**
     * 处理一条计费事件, 写 {@code t_billing_event_log} + 必要时写 {@code t_billing_accrual}.
     *
     * @param event 业务事件 DTO (见 {@link BillingEventDto})
     * @return 成功创建 accrual 时返回 accrual 实体; 重复 / NO_RULE 时返回 null。
     *         <b>求值失败时不是返回 null, 而是抛异常</b>(见下面的 {@code @throws}) ——
     *         失败取证行(OPEN_FAILED accrual)在抛出之前<b>尽力</b>写好(写库失败只记 log.error, <b>不顶掉</b>异常 —— 见 A3)
     * @throws com.lumen.finance.exception.FinanceException 仅在求值失败时抛 EXPRESSION_INVALID,
     *         异常由调用方 catch 并自行决定如何处理 (4.9 起 listener 会把它<b>抛回</b>
     *         {@code OutboxDispatcher} ⇒ 会进 outbox 的退避重投链路, 达 {@code max_retries}
     *         转 {@code DEAD_LETTER}; <b>仅 listener 这条路如此</b> ——
     *         {@link #estimateAndAccrue} 那条路把异常吞掉, 没有重试)
     */
    BillingAccrual accrue(BillingEventDto event);

    /**
     * 同步估价 (不写库) — Iteration 4.5B.1.
     * <p>优先级: CustomerRateOverride (命中→返 base_amount) → BillingRule Aviator 求值 → miss 返 EstimateResult.none().
     * <p>用于 portal 端 preview 端点, 性能预算 < 200ms.
     *
     * @param tenantId     租户 ID
     * @param customerId   客户 ID
     * @param businessType 业务类型 (LAST_MILE / WAREHOUSE_IN / WAREHOUSE_OUT / ORDER)
     * @param env          求值环境 (weight / distance / quantity / stopCount / totalWeightKg)
     * @return EstimateResult (amount / source / ruleId / overrideId / currency / breakdown)
     * @throws com.lumen.finance.exception.FinanceException 仅在 Aviator 求值失败时抛 EXPRESSION_INVALID
     */
    EstimateResult estimate(Long tenantId, Long customerId, String businessType, Map<String, Object> env);

    /**
     * 同步估价 + 写 accrual (Iteration 4.5B.1).
     * <p>用于 portal 端 createForCustomer 时调: 先 estimate 拿到结果 (供 DO 持久化时记录 sourceAmount),
     * 再走 accrue 写 OPEN accrual. 失败不抛 — DO 创建是关键路径, finance 侧失败只留
     * OPEN_FAILED 取证行 (供将来补单/重试使用).
     * <p>失败路径: 在 REQUIRES_NEW 事务里写 OPEN_FAILED accrual (与 accrue 内部的失败取证对称).
     *
     * <p><b>事务边界</b>: 本实现自带 {@code @Transactional} (REQUIRED) —— 调用方无事务时自己开一个,
     * 有事务时加入。注解只放在实现类上 (接口上不放): Spring 的事务属性解析是「先查目标类方法,
     * 目标类方法上没有才回退查接口方法」—— 注解落在实现类上才是权威来源, 接口上那份只是
     * 回退路径 (解析时若只拿到接口类就查不到)。
     *
     * @param event 业务事件 DTO (含 sourceEventId = doId, businessType = LAST_MILE,
     *              counterpartyId = customerId, env = {weight, distance, stopCount})
     */
    void estimateAndAccrue(BillingEventDto event);

    /**
     * 4.5C-1 — 纯读预检: 该 sourceEventId 的应计当前是否可冲销.
     *
     * <p>不修改任何数据。供 {@code cancelForCustomer} 在改 DO 状态<b>之前</b>调用,
     * 让被拒绝的取消不会留下"DO 已 CANCELLED 但账上仍有应计"的半成品单。
     *
     * <p>查不到 / OPEN / OPEN_FAILED / RELEASED 一律放行。
     * 已 CONVERTED / LOCKED 抛
     * {@link FinanceErrorCode#ACCRUAL_ALREADY_CONVERTED} (409_004)。
     *
     * <p>只查 {@code business_type = LAST_MILE} 的应计（门户取消路径的既有范围）;
     * 其它 business_type 查不到即视为放行。
     *
     * @param tenantId     租户 ID
     * @param sourceEventId 业务源 ID — 门户路径下即 {@code String.valueOf(doId)}
     */
    void assertReversible(Long tenantId, String sourceEventId);

    /**
     * 4.5C-1 — 按 sourceEventId 冲销一笔应计 (门户取消订单时调用).
     *
     * <p>幂等: 查不到 / 已 RELEASED / {@code tenantId|sourceEventId} 任一为 null 一律视为成功。
     * 已 CONVERTED / LOCKED 抛 {@link FinanceErrorCode#ACCRUAL_ALREADY_CONVERTED} (409_004).
     *
     * <p><b>范围</b>: 只匹配 {@code business_type = LAST_MILE} 的应计 (与
     * {@link #assertReversible} 同范围)。传入别的 business_type 会走「查不到即视为成功」
     * 这条分支 —— 静默不动账, 正是 4.5C-1 要消灭的那类账实不符。接新业务类型前
     * 必须先扩 {@code findBySourceEventId} 的过滤条件。
     *
     * <p>真正的释放在 REQUIRES_NEW 独立事务里跑 ——
     * {@code AccrualService.release} 自身标 {@code @Transactional} (REQUIRED 传播),
     * 直接调会加入调用方 (cancelForCustomer) 的事务; 一旦 release 抛异常, 默认配置下
     * Spring 会把外层事务标 rollback-only, dispatch 侧 catch 掉继续走的话会在 commit
     * 时抛 {@code UnexpectedRollbackException} —— "冲销失败不阻塞取消" 就变成了
     * "整单取消失败". 独立事务里失败只回滚自己.
     *
     * <p>用 {@code TransactionTemplate.executeWithoutResult} 而非
     * {@code @Transactional(REQUIRES_NEW)}: 同 bean 自调用会绕过 Spring 代理, 注解形同虚设。
     * 这一处写法的干净样板见 {@code BillingRuleServiceImpl.commitInvalidAndAudit}
     * (注: {@code estimateAndAccrue → accrue} 的同 bean 自调用问题已由 4.5D-1 查清并收口 ——
     * 自调用**没有**造成写入不原子: 唯一生产调用方 {@code createForCustomer} 自带
     * {@code @Transactional} 兜住, listener 侧是跨 bean 调用走代理、事务生效。自调用唯一的后果是
     * {@code accrue} 失去了自己独立的事务边界(**契约隐患, 不是正在流血的 bug**), 已由
     * {@code estimateAndAccrue} 上的 {@code @Transactional} 护栏补上。详见 README.dev.md §15.18)。
     *
     * <p><b>代价</b>: 冲销与 DO 状态变更<b>不原子</b> —— 冲销先独立提交, 若外层随后回滚,
     * 结果是 "应计已 RELEASED 而订单仍在 PENDING_DISPATCH" (在飞订单被少计费)。
     * 这个方向可观测可补, 反向 (虚增收入) 不可逆, 故取此取舍.
     *
     * <p><b>返回值仅供日志/审计, 调用方无需判断</b> — 冲销成功与否完全由「是否抛异常」
     * 表达。dispatch 侧 (cancelForCustomer) 只需 try/catch, 不要 switch outcome.
     *
     * @param tenantId      租户 ID
     * @param sourceEventId 业务源 ID — 门户路径下即 {@code String.valueOf(doId)}
     * @param reason        写入 accrual.error_msg 留痕
     */
    BillingReversalResult reversalForSourceEventId(Long tenantId, String sourceEventId, String reason);

    /**
     * 4.5C-1 — 冲销结果.
     *
     * @param outcome  取 {@link #OUTCOME_RELEASED} / {@link #OUTCOME_ALREADY_RELEASED}
     *                 / {@link #OUTCOME_NOT_FOUND} 之一
     * @param accrualId 命中的 accrual 主键; {@link #OUTCOME_NOT_FOUND} 时为 null
     */
    record BillingReversalResult(String outcome, Long accrualId) {
        /** 本次释放 (本次调用真的调了 release, 应计从 OPEN/OPEN_FAILED 转 RELEASED). */
        public static final String OUTCOME_RELEASED = "RELEASED";
        /** 已释放 (幂等跳过 — 历史 cancel 已经处理过, 本次不再动). */
        public static final String OUTCOME_ALREADY_RELEASED = "ALREADY_RELEASED";
        /** 无应计 (查询不到 — createForCustomer 有 "不写 accrual" 路径 / 入参为 null). */
        public static final String OUTCOME_NOT_FOUND = "NOT_FOUND";
    }
}
