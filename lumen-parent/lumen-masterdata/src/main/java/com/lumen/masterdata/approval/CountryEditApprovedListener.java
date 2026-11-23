package com.lumen.masterdata.approval;

import cn.hutool.json.JSONUtil;
import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.events.CountryEditApprovedEvent;
import com.lumen.masterdata.entity.SysCountry;
import com.lumen.masterdata.mapper.SysCountryMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 消费 {@link CountryEditApprovedEvent}，把审批通过的变更应用到 sys_country。
 *
 * <p>放在 {@code lumen-masterdata} 而不是 {@code lumen-extension}：
 * 消费事件 + 调用 masterdata mapper，如果放 extension 就要 extension 反向依赖
 * masterdata，违反 §2.3 "lumen-extension 不依赖任何 lumen-* module"。
 * 反过来 masterdata 依赖 extension 是允许的。
 *
 * <p><b>执行位置 (4.9):</b> 由 {@code OutboxDispatcher} 在 outbox 线程池
 * ({@code outboxExecutor}) + 独立事务里调用 —— listener <b>不再标
 * {@code @Async}</b>（4.9 之前自己带 {@code @Async}, 异常回不到 dispatcher,
 * outbox 行照样标 DONE ⇒ 审批通过后国家名没改成功也不会重试）。
 * {@code outboxExecutor} 线程的
 * {@link TenantContext} ThreadLocal 是空的（dispatcher 路径不携带）；
 * 这里从事件本身取 {@code tenantId} 设到上下文，保证
 * {@code sys_country} 多租户拦截器能命中正确的租户行 —— 不然
 * {@code countryMapper.updateById} 会加 {@code AND tenant_id = 0}，
 * 而生产环境的 country 可能是任意 tenant_id，导致 0 行被更新。
 *
 * <p><b>失败处理 (4.9):</b> listener <b>会把异常抛回</b> dispatcher —— dispatcher
 * 记一次失败 ({@code retry_count+1}、写 {@code last_error}) 并按退避表重投;
 * 达到 {@code max_retries} 转 {@code DEAD_LETTER}。
 * <b>⚠ 但「{@code updateById} 影响 0 行」不算失败</b>: 国家行不存在 / tenant 不匹配 /
 * 软删 都只返回 0 而<b>不抛异常</b> ⇒ 正常返回 ⇒ dispatcher 记 DONE ⇒
 * 「审批通过但国家名没改成功」既不会被重投、也不会进死信。
 *
 * <p>⚠ 另外: 本 listener 传的是<b>新建实体</b>(version 为 null) ⇒ MP 的乐观锁拦截器
 * 直接跳过 version 条件 ⇒ 并发改名<b>不会</b>被乐观锁挡住, 而是后写者覆盖先写者。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CountryEditApprovedListener {
    private final SysCountryMapper countryMapper;

    @EventListener
    public void on(CountryEditApprovedEvent event) throws Exception {
        try {
            TenantContext.set(event.getTenantId());
            Map<String, Object> changes = JSONUtil.toBean(event.getSnapshot(), Map.class);
            SysCountry update = new SysCountry();
            update.setId(event.getCountryId());
            // 仅应用允许的字段（nameCn / nameEn）；id/tenantId/version 不允许走审批通道改。
            // status 变更必须走 C2 状态机（SysCountryServiceImpl.changeState + t_state_transition），
            // 审批通道直接 setStatus 等于绕过状态机非法迁移 —— 这是
            // ApprovalFlowIT#scenario9b_payloadStatusInjection_isIgnoredByListener 暴露的 bug。
            if (changes.containsKey("nameCn")) update.setNameCn((String) changes.get("nameCn"));
            if (changes.containsKey("nameEn")) update.setNameEn((String) changes.get("nameEn"));
            int rows = countryMapper.updateById(update);
            log.info("Country {} updated by approval: {} rows", event.getCountryId(), rows);
        } finally {
            TenantContext.clear();
        }
    }
}
