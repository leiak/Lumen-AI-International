package com.lumen.customs.service;

import com.lumen.customs.entity.CustomerAddress;

/** 客户地址查询：优先默认地址. */
public interface CustomerAddressService {
    CustomerAddress defaultAddress(Long tenantId, Long customerId);
}
