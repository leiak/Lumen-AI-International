package com.lumen.quotation.service;

import java.math.BigDecimal;

/** 客户授信额度：占用 / 释放 / 转委托固化. */
public interface CustomerCreditService {
    boolean isEnabled();

    /** CAS 占用；额度不足抛 CREDIT_INSUFFICIENT. */
    void hold(Long tenantId, Long customerId, BigDecimal amount);

    /** 释放占用；重复释放不会把 credit_hold 扣成负数. */
    void release(Long tenantId, Long customerId, BigDecimal amount);

    /** 转委托固化：credit_used += amount，credit_hold -= amount. */
    void capture(Long tenantId, Long customerId, BigDecimal amount);
}
