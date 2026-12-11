package com.lumen.customs.service.impl;

import com.lumen.customs.entity.CustomsDeclaration;
import com.lumen.customs.entity.CustomsDeclarationItem;
import com.lumen.customs.entity.HsCode;
import com.lumen.customs.service.HsCodeService;
import com.lumen.customs.service.TaxCalculator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/** 按 HS 税率 × 申报价值预估关税 + VAT. */
@Component
@RequiredArgsConstructor
public class DefaultTaxCalculator implements TaxCalculator {

    private final HsCodeService hsCodeService;

    @Override
    public BigDecimal calculate(CustomsDeclaration declaration, CustomsDeclarationItem item) {
        HsCode hs = hsCodeService.findActive(declaration.getTenantId(), item.getHsCode());
        if (hs == null) return BigDecimal.ZERO;
        BigDecimal base = item.getTotalValue() != null ? item.getTotalValue() : BigDecimal.ZERO;
        boolean isImport = declaration.getDeclarationType() != null
                && declaration.getDeclarationType().toUpperCase().contains("IMPORT");
        BigDecimal dutyRate = isImport
                ? nz(hs.getImportTaxRate()) : nz(hs.getExportTaxRate());
        return base.multiply(dutyRate.add(nz(hs.getVatRate()))).setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
