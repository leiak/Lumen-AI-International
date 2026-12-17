package com.lumen.customs.service;

import com.lumen.common.export.ExportSupport;
import com.lumen.customs.CustomsException;
import com.lumen.customs.dto.CustomsDtos;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 4.28-T2 — 报关导出服务：按筛选取 list、映射 14 列、xlsx/pdf 双格式、非法格式报错。 */
class CustomsExportServiceTest {

    private CustomsDeclarationService delegate;
    private CustomsExportService service;

    @BeforeEach
    void setUp() {
        delegate = Mockito.mock(CustomsDeclarationService.class);
        service = new CustomsExportService(delegate);
    }

    private CustomsDtos.View view() {
        return new CustomsDtos.View(
                1L, "DEC-2026-0001", "CUS-1", 7L,
                "EXPORT", "RELEASED", new BigDecimal("1234.50"), new BigDecimal("96.25"),
                "VERIFIED", "req-1",
                LocalDateTime.of(2026, 12, 17, 9, 30), LocalDateTime.of(2026, 12, 17, 14, 0),
                "备注", List.of()
        );
    }

    @Test
    void exportXlsx_usesListWithFilters_andWritesColumns() throws Exception {
        when(delegate.list(1L, "RELEASED", 7L)).thenReturn(List.of(view()));

        byte[] bytes = service.export(1L, "RELEASED", 7L, "xlsx");

        verify(delegate).list(1L, "RELEASED", 7L);
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var row = wb.getSheetAt(0).getRow(1);
            assertThat(row.getCell(0).getStringCellValue()).isEqualTo("DEC-2026-0001");
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("CUS-1");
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
    void exportIllegalFormat_throwsParamInvalid() {
        assertThatThrownBy(() -> service.export(1L, null, null, "doc"))
                .isInstanceOf(CustomsException.class);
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
