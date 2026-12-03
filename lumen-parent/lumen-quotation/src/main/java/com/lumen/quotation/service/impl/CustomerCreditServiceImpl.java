package com.lumen.quotation.service.impl;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.quotation.QuotationErrorCode;
import com.lumen.quotation.QuotationException;
import com.lumen.quotation.entity.CustomerCredit;
import com.lumen.quotation.mapper.CustomerCreditMapper;
import com.lumen.quotation.service.CustomerCreditService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Objects;

/** 授信额度读写. 默认关闭（客户额度主数据尚未全员初始化，失败即安全）. */
@Service
@RequiredArgsConstructor
public class CustomerCreditServiceImpl implements CustomerCreditService {
    @Value("${quotation.credit.check-enabled:false}")
    private boolean enabled;

    private final CustomerCreditMapper mapper;

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    @Override
    @Transactional
    public void hold(Long tenantId, Long customerId, BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) return;
        require(tenantId, customerId);
        int rows = mapper.update(null, new LambdaUpdateWrapper<CustomerCredit>()
            .setSql("credit_hold = credit_hold + {0}", amount)
            .eq(CustomerCredit::getTenantId, tenantId)
            .eq(CustomerCredit::getCustomerId, customerId)
            .apply("credit_limit - credit_used - credit_hold >= {0}", amount));
        if (rows == 0) {
            throw new QuotationException(QuotationErrorCode.CREDIT_INSUFFICIENT,
                "可用授信不足: customerId=" + customerId + ", amount=" + amount);
        }
    }

    @Override
    @Transactional
    public void release(Long tenantId, Long customerId, BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) return;
        if (mapper.selectOne(selector(tenantId, customerId)) == null) return;
        mapper.update(null, new LambdaUpdateWrapper<CustomerCredit>()
            .setSql("credit_hold = GREATEST(0, credit_hold - {0})", amount)
            .eq(CustomerCredit::getTenantId, tenantId)
            .eq(CustomerCredit::getCustomerId, customerId));
    }

    @Override
    @Transactional
    public void capture(Long tenantId, Long customerId, BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) return;
        require(tenantId, customerId);
        mapper.update(null, new LambdaUpdateWrapper<CustomerCredit>()
            .setSql("credit_used = credit_used + {0}, credit_hold = GREATEST(0, credit_hold - {0})", amount)
            .eq(CustomerCredit::getTenantId, tenantId)
            .eq(CustomerCredit::getCustomerId, customerId));
    }

    private void require(Long tenantId, Long customerId) {
        if (mapper.selectOne(selector(tenantId, customerId)) == null) {
            throw new QuotationException(QuotationErrorCode.CREDIT_NOT_CONFIGURED,
                "客户授信额度未配置: customerId=" + customerId);
        }
    }

    private static com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<CustomerCredit>
        selector(Long tenantId, Long customerId) {
        return new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<CustomerCredit>()
            .eq(CustomerCredit::getTenantId, tenantId)
            .eq(CustomerCredit::getCustomerId, customerId);
    }
}
