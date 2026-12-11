package com.lumen.customs.service;

import com.lumen.customs.CustomsException;
import com.lumen.customs.dto.CustomsDtos;
import com.lumen.customs.entity.CustomsDeclaration;
import com.lumen.customs.entity.CustomsDeclarationItem;
import com.lumen.customs.entity.HsCode;
import com.lumen.customs.service.impl.DefaultTaxCalculator;
import com.lumen.customs.service.impl.LoggingCustomsGateway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomsGatewayAndTaxTest {

    @Mock private HsCodeService hsCodeService;

    @Test
    @DisplayName("网关同 request_id 幂等，失败注入抛异常")
    void gatewayIdempotentAndFailsInjected() {
        CustomsGateway gateway = new LoggingCustomsGateway();
        CustomsDtos.GatewayAck first = gateway.submit("DEC-1", "REQ-1");
        CustomsDtos.GatewayAck second = gateway.submit("DEC-1", "REQ-1");

        assertThat(second).isEqualTo(first);
        assertThat(first.accepted()).isTrue();
        assertThatThrownBy(() -> gateway.submit("DEC-2", "REQ-FAIL-1"))
                .isInstanceOf(CustomsException.class);
    }

    @Test
    @DisplayName("出口按出口税率+VAT 计算税费")
    void taxUsesExportRateForExport() {
        when(hsCodeService.findActive(1L, "8471")).thenReturn(hs());
        CustomsDeclaration declaration = declaration("EXPORT");
        CustomsDeclarationItem item = item();

        BigDecimal tax = new DefaultTaxCalculator(hsCodeService).calculate(declaration, item);

        assertThat(tax).isEqualByComparingTo("260.00");
    }

    @Test
    @DisplayName("进口按进口税率+VAT 计算税费")
    void taxUsesImportRateForImport() {
        when(hsCodeService.findActive(1L, "8471")).thenReturn(hs());
        CustomsDeclaration declaration = declaration("IMPORT");
        CustomsDeclarationItem item = item();

        BigDecimal tax = new DefaultTaxCalculator(hsCodeService).calculate(declaration, item);

        assertThat(tax).isEqualByComparingTo("180.00");
    }

    private static CustomsDeclaration declaration(String type) {
        CustomsDeclaration row = new CustomsDeclaration();
        row.setTenantId(1L);
        row.setDeclarationType(type);
        return row;
    }

    private static CustomsDeclarationItem item() {
        CustomsDeclarationItem item = new CustomsDeclarationItem();
        item.setHsCode("8471");
        item.setTotalValue(new BigDecimal("1000.00"));
        return item;
    }

    private static HsCode hs() {
        HsCode hs = new HsCode();
        hs.setImportTaxRate(new BigDecimal("0.05"));
        hs.setExportTaxRate(new BigDecimal("0.13"));
        hs.setVatRate(new BigDecimal("0.13"));
        hs.setEffectiveFrom(LocalDate.of(2026, 1, 1));
        return hs;
    }
}
