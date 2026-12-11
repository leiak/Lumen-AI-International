package com.lumen.customs.service;

import com.lumen.customs.entity.CustomsDeclaration;
import com.lumen.customs.entity.CustomsDeclarationItem;

import java.math.BigDecimal;

/** 税费预计算：只算数，不写财务账. */
public interface TaxCalculator {
    BigDecimal calculate(CustomsDeclaration declaration, CustomsDeclarationItem item);
}
