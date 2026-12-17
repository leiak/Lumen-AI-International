package com.lumen.quotation.service;

import com.lumen.quotation.QuotationException;
import com.lumen.quotation.dto.InquiryDtos;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 4.30-T1 — 询价导出服务：按筛选取 list、映射列、xlsx/pdf 双格式、非法格式不查库。 */
class InquiryExportServiceTest {

    private InquiryService delegate;
    private InquiryExportService service;

    @BeforeEach
    void setUp() {
        delegate = Mockito.mock(InquiryService.class);
        service = new InquiryExportService(delegate);
    }

    private InquiryDtos.View view() {
        return new InquiryDtos.View(
                1L, 1L, "INQ-2026-0001", "QUOTING", 7L,
                "张三", "13800000000", "CNSHA", "USLAX",
                LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 18), true,
                LocalDateTime.of(2026, 12, 17, 10, 0), LocalDateTime.of(2026, 12, 17, 11, 30),
                3L, 5L, 9L, "备注", List.of()
        );
    }

    @Test
    void exportXlsx_usesListWithFilters_andWritesColumns() throws Exception {
        when(delegate.list(1L, "QUOTING", 7L)).thenReturn(List.of(view()));

        byte[] bytes = service.export(1L, "QUOTING", 7L, "xlsx");

        verify(delegate).list(1L, "QUOTING", 7L);
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var row = wb.getSheetAt(0).getRow(1);
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("INQ-2026-0001");
            assertThat(row.getCell(2).getStringCellValue()).isEqualTo("QUOTING");
            assertThat(row.getCell(10).getStringCellValue()).isEqualTo("true");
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

    @Test
    void exportRowWithNullFields_rendersBlankCells() throws Exception {
        InquiryDtos.View sparse = new InquiryDtos.View(
                2L, 1L, "INQ-2026-0002", "PENDING_ASSIGN", null,
                null, null, "CNSHA", "USLAX", null, null, null, null, null, null, null, null, null, List.of()
        );
        when(delegate.list(1L, null, null)).thenReturn(List.of(sparse));

        byte[] bytes = service.export(1L, null, null, "xlsx");

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var row = wb.getSheetAt(0).getRow(1);
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("INQ-2026-0002");
            assertThat(row.getCell(4).getStringCellValue()).isEmpty();
        }
    }
}
