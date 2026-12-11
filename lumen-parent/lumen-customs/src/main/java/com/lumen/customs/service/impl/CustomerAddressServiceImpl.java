package com.lumen.customs.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.customs.entity.CustomerAddress;
import com.lumen.customs.mapper.CustomerAddressMapper;
import com.lumen.customs.service.CustomerAddressService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;

/** 优先取 is_default 地址，否则取最新一条. */
@Service
@RequiredArgsConstructor
public class CustomerAddressServiceImpl implements CustomerAddressService {

    private final CustomerAddressMapper mapper;

    @Override
    public CustomerAddress defaultAddress(Long tenantId, Long customerId) {
        if (customerId == null) return null;
        List<CustomerAddress> rows = mapper.selectList(new LambdaQueryWrapper<CustomerAddress>()
                .eq(CustomerAddress::getTenantId, tenantId)
                .eq(CustomerAddress::getCustomerId, customerId));
        return rows.stream()
                .sorted(Comparator.comparing((CustomerAddress a) -> Boolean.TRUE.equals(a.getIsDefault())).reversed()
                        .thenComparing(CustomerAddress::getId, Comparator.reverseOrder()))
                .findFirst().orElse(null);
    }
}
