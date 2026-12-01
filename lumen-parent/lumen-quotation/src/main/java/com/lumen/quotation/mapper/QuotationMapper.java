package com.lumen.quotation.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lumen.quotation.entity.Quotation;
import org.apache.ibatis.annotations.Mapper;

/** Quotation mapper. */
@Mapper
public interface QuotationMapper extends BaseMapper<Quotation> {
}
