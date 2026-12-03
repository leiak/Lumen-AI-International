package com.lumen.quotation.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lumen.quotation.entity.CustomerCredit;
import org.apache.ibatis.annotations.Mapper;

/** 客户授信额度 mapper. */
@Mapper
public interface CustomerCreditMapper extends BaseMapper<CustomerCredit> {
}
