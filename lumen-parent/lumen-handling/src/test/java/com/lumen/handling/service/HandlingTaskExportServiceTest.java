package com.lumen.handling.service;

import com.lumen.handling.HandlingException;
import com.lumen.handling.dto.HandlingDtos;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 4.32-T2 — 转运任务导出服务：按筛选取 list、映射 13 列、xlsx/pdf、非法格式不查库。 */
class HandlingTaskExportServiceTest {

    private TransshipmentService delegate;
    private HandlingTaskExportService service;

    @BeforeEach
    void setUp() {
        delegate = Mockito.mock(TransshipmentService.class);
        service = new HandlingTaskExportService(delegate);
    }

    private HandlingDtos.TaskView view() {
        return new HandlingDtos.TaskView(
                1L, "HT-2026-0001", 11L, 31L, 32L, 41L,
                "TRANSSHIP", "IN_PROGRESS", 51L,
                LocalDateTime.of(2026, 12, 20, 8, 0), LocalDateTime.of(2026, 12, 20, 10, 0),
                "req-1", "备注"
        );
    }

    @Test
    void exportXlsx_usesListWithFilters_andWritesColumns() throws Exception {
        when(delegate.list(1L, "IN_PROGRESS", 11L)).thenReturn(List.of(view()));

        byte[] bytes = service.export(1L, "IN_PROGRESS", 11L, "xlsx");

        verify(delegate).list(1L, "IN_PROGRESS", 11L);
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var row = wb.getSheetAt(0).getRow(1);
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("HT-2026-0001");
            assertThat(row.getCell(6).getStringCellValue()).isEqualTo("TRANSSHIP");
            assertThat(row.getCell(7).getStringCellValue()).isEqualTo("IN_PROGRESS");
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

        byte[] bytes = service.export(1L, null, null, "");

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(1);
        }
    }

    @Test
    void exportIllegalFormat_throwsParamInvalid_withoutQuerying() {
        assertThatThrownBy(() -> service.export(1L, null, null, "doc"))
                .isInstanceOf(HandlingException.class);
        verify(delegate, never()).list(any(), any(), any());
    }

    @Test
    void exportRowWithNullFields_rendersBlankCells() throws Exception {
        HandlingDtos.TaskView sparse = new HandlingDtos.TaskView(
                2L, "HT-2026-0002", 11L, null, null, null,
                "TRANSSHIP", "PENDING", null, null, null, null, null
        );
        when(delegate.list(1L, null, null)).thenReturn(List.of(sparse));

        byte[] bytes = service.export(1L, null, null, "xlsx");

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var row = wb.getSheetAt(0).getRow(1);
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("HT-2026-0002");
            assertThat(row.getCell(3).getStringCellValue()).isEmpty();
        }
    }
}
