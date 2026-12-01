package com.lumen.quotation.service;

import com.lumen.common.tenant.TenantContext;
import com.lumen.quotation.entity.Quotation;
import com.lumen.quotation.mapper.QuotationMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("QuotationSlaScanner")
class QuotationSlaScannerTest {

    @Mock private QuotationMapper mapper;
    @Mock private QuotationService service;

    @AfterEach
    void clean() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("只把 valid_until 已过的行转 EXPIRED，未过期的行不动")
    void scan_expiresOverdueRows_andSkipsFresh() {
        when(mapper.selectList(any())).thenReturn(List.of(
            quotation(1L, LocalDateTime.now().minusMinutes(1)),
            quotation(2L, LocalDateTime.now().plusMinutes(30))));

        new QuotationSlaScanner(mapper, service).scanTenant(1L);

        verify(service).expire(1L, 1L);
        verify(service, never()).expire(1L, 2L);
    }

    @Test
    @DisplayName("TenantContext 借了要还：扫描后恢复到调用前的值")
    void scan_borrowsAndRestoresTenantContext() {
        TenantContext.set(99L);
        when(mapper.selectList(any())).thenReturn(List.of());

        new QuotationSlaScanner(mapper, service).scanTenant(1L);

        verify(mapper).selectList(any());
        assertThat(TenantContext.get()).isEqualTo(99L);
    }

    private static Quotation quotation(long id, LocalDateTime validUntil) {
        Quotation q = new Quotation();
        q.setId(id);
        q.setTenantId(1L);
        q.setQuotationStatus("SENT");
        q.setValidUntil(validUntil);
        return q;
    }
}
