package com.lumen.quotation.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.common.tenant.TenantContext;
import com.lumen.quotation.entity.Quotation;
import com.lumen.quotation.mapper.QuotationMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 报价有效期扫描器 (4.13 Task 9).
 *
 * <p>与 4.11 的 SLA 扫描器同纪律：定时线程上 TenantContext 是空的，必须「借了要还」，
 * 否则 MyBatis-Plus 租户拦截器按 tid=0 过滤，一行也扫不到。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class QuotationSlaScanner {
    private final QuotationMapper quotationMapper;
    private final QuotationService quotationService;

    /** 当前没有 sys_tenant 表（4.11 遗留），与升级扫描器同样先用默认租户 1。 */
    private static final List<Long> DEFAULT_TENANTS = List.of(1L);

    @Scheduled(fixedDelayString = "${quotation.sla.scan-ms:300000}")
    public void scan() {
        for (Long tenantId : DEFAULT_TENANTS) {
            scanTenant(tenantId);
        }
    }

    public void scanTenant(Long tenantId) {
        Long previous = TenantContext.get();
        try {
            TenantContext.set(tenantId);
            LocalDateTime now = LocalDateTime.now();
            List<Quotation> candidates = quotationMapper.selectList(new LambdaQueryWrapper<Quotation>()
                .eq(Quotation::getTenantId, tenantId)
                .in(Quotation::getQuotationStatus, "SENT", "VIEWED"));
            for (Quotation row : candidates) {
                if (row.getValidUntil() == null || now.isBefore(row.getValidUntil())) continue;
                try {
                    quotationService.expire(tenantId, row.getId());
                } catch (RuntimeException e) {
                    // 单行失败（例如并发已被采纳）不影响其余行；下一轮再试
                    log.warn("quotation {} expire failed: {}", row.getId(), e.getMessage());
                }
            }
        } finally {
            TenantContext.clear();
            if (previous != null) TenantContext.set(previous);
        }
    }
}
