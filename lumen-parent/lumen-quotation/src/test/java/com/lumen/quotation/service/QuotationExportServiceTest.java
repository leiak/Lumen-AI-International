package com.lumen.quotation.service;

import com.lumen.quotation.QuotationException;
import com.lumen.quotation.dto.QuotationDtos;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 4.30-T1 — 报价导出服务：按筛选取 list、映射列、xlsx/pdf 双格式、非法格式不查库。 */
class QuotationExportServiceTest {

    private QuotationService delegate;
    private QuotationExportService service;

    @BeforeEach
    void setUp() {
        delegate = Mockito.mock(QuotationService.class);
        service = new QuotationExportService(delegate);
    }

    private QuotationDtos.View view() {
        return new QuotationDtos.View(
                1L, 1L, "QT-2026-0001", 5L, 7L,
                "SENT", "APPROVED",
                new BigDecimal("1000.00"), new BigDecimal("50.00"), new BigDecimal("950.00"),
                new BigDecimal("800.00"), new BigDecimal("150.00"), new BigDecimal("15.79"),
                "USD", LocalDateTime.of(2026, 12, 24, 0, 0), new BigDecimal("7.10"),
                LocalDate.of(2026, 12, 17), LocalDateTime.of(2026, 12, 17, 12, 0), 9L,
                List.of()
        );
    }

    @Test
    void exportXlsx_usesListWithFilters_andWritesColumns() throws Exception {
        when(delegate.list(1L, "SENT", 7L)).thenReturn(List.of(view()));

        byte[] bytes = service.export(1L, "SENT", 7L, "xlsx");

        verify(delegate).list(1L, "SENT", 7L);
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var row = wb.getSheetAt(0).getRow(1);
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("QT-2026-0001");
            assertThat(row.getCell(4).getStringCellValue()).isEqualTo("SENT");
            assertThat(row.getCell(6).getStringCellValue()).isEqualTo("1000.00");
            assertThat(row.getCell(12).getStringCellValue()).isEqualTo("USD");
        }
    }

    @Test
    void exportPdf_producesPdfBytes() {
        when(delegate.list(1L, null, null)).thenReturn(List.of(view()));

        byte[] bytes = service.export(1L, null, null, "pdf");

        assertThat(bytes.length).isGreaterThan(500);
        assertThat(new String(bytes, 0, 5, java.nio.charset.StandardCharsets.ISO_8859_1))
                .isEqualTo("%PDF-");
    }

    @Test
    void exportBlankFormat_defaultsToXlsx() throws Exception {
        when(delegate.list(1L, null, null)).thenReturn(List.of(view()));

        byte[] bytes = service.export(1L, null, null, "  ");

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(1);
        }
    }

    @Test
    void exportIllegalFormat_throwsParamInvalid_withoutQuerying() {
        assertThatThrownBy(() -> service.export(1L, null, null, "doc"))
                .isInstanceOf(QuotationException.class);
        verify(delegate, never()).list(any(), any(), any());
    }

    @Test
    void exportEmptyRows_stillWritesHeader() throws Exception {
        when(delegate.list(1L, null, null)).thenReturn(List.of());

        byte[] bytes = service.export(1L, null, null, "xlsx");

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            assertThat(wb.getSheetAt(0).getLastRowNum()).isEqualTo(0);
        }
    }
}
