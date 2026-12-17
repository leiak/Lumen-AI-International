package com.lumen.segment.service;

import com.lumen.segment.SegmentException;
import com.lumen.segment.dto.SegmentDtos;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 4.32-T1 — 运输段导出服务：按筛选取 list、映射 14 列、xlsx/pdf、非法格式不查库。 */
class SegmentExportServiceTest {

    private SegmentService delegate;
    private SegmentExportService service;

    @BeforeEach
    void setUp() {
        delegate = Mockito.mock(SegmentService.class);
        service = new SegmentExportService(delegate);
    }

    private SegmentDtos.View view() {
        return new SegmentDtos.View(
                1L, "SEG-01", 11L, 1, "OCEAN",
                100L, 200L, 300L, LocalDate.of(2026, 12, 20), LocalDate.of(2027, 1, 5),
                "IN_TRANSIT", 900L, "req-1", "备注"
        );
    }

    @Test
    void exportXlsx_usesListWithFilters_andWritesColumns() throws Exception {
        when(delegate.list(1L, "IN_TRANSIT", 11L, "OCEAN")).thenReturn(List.of(view()));

        byte[] bytes = service.export(1L, "IN_TRANSIT", 11L, "OCEAN", "xlsx");

        verify(delegate).list(1L, "IN_TRANSIT", 11L, "OCEAN");
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var row = wb.getSheetAt(0).getRow(1);
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("SEG-01");
            assertThat(row.getCell(4).getStringCellValue()).isEqualTo("OCEAN");
            assertThat(row.getCell(10).getStringCellValue()).isEqualTo("IN_TRANSIT");
        }
    }

    @Test
    void exportPdf_producesPdfBytes() {
        when(delegate.list(1L, null, null, null)).thenReturn(List.of(view()));

        byte[] bytes = service.export(1L, null, null, null, "pdf");

        assertThat(bytes.length).isGreaterThan(500);
        assertThat(new String(bytes, 0, 5, java.nio.charset.StandardCharsets.ISO_8859_1))
                .isEqualTo("%PDF-");
    }

    @Test
    void exportBlankFormat_defaultsToXlsx() throws Exception {
        when(delegate.list(1L, null, null, null)).thenReturn(List.of(view()));

        byte[] bytes = service.export(1L, null, null, null, " ");

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(1);
        }
    }

    @Test
    void exportIllegalFormat_throwsParamInvalid_withoutQuerying() {
        assertThatThrownBy(() -> service.export(1L, null, null, null, "doc"))
                .isInstanceOf(SegmentException.class);
        verify(delegate, never()).list(any(), any(), any(), any());
    }

    @Test
    void exportRowWithNullFields_rendersBlankCells() throws Exception {
        SegmentDtos.View sparse = new SegmentDtos.View(
                2L, "SEG-02", 11L, 2, "TRUCK", null, null, null,
                null, null, "PENDING", null, null, null
        );
        when(delegate.list(1L, null, null, null)).thenReturn(List.of(sparse));

        byte[] bytes = service.export(1L, null, null, null, "xlsx");

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var row = wb.getSheetAt(0).getRow(1);
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("SEG-02");
            assertThat(row.getCell(5).getStringCellValue()).isEmpty();
        }
    }
}
