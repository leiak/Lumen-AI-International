package com.lumen.booking.service;

import com.lumen.booking.BookingException;
import com.lumen.booking.dto.BookingDtos;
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

/** 4.31-T1 — 订舱导出服务：按筛选取 list、映射 18 列、xlsx/pdf、非法格式不查库、空值容忍。 */
class BookingExportServiceTest {

    private BookingService delegate;
    private BookingExportService service;

    @BeforeEach
    void setUp() {
        delegate = Mockito.mock(BookingService.class);
        service = new BookingExportService(delegate);
    }

    private BookingDtos.View view() {
        return new BookingDtos.View(
                1L, "BK-2026-0001", 11L, 21L,
                "BOOKED", "PORTAL", "SO-123", "req-1",
                LocalDate.of(2026, 12, 20), LocalDate.of(2027, 1, 5), "备注",
                "EVER GIVEN", "V001", "CNSHA", "USLAX",
                LocalDateTime.of(2026, 12, 18, 12, 0), "CT-01", "40HC",
                List.of(),
                null, null, null, null, 0, null
        );
    }

    @Test
    void exportXlsx_usesListWithFilters_andWritesColumns() throws Exception {
        when(delegate.list(1L, "BOOKED", 11L)).thenReturn(List.of(view()));

        byte[] bytes = service.export(1L, "BOOKED", 11L, "xlsx");

        verify(delegate).list(1L, "BOOKED", 11L);
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var row = wb.getSheetAt(0).getRow(1);
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("BK-2026-0001");
            assertThat(row.getCell(4).getStringCellValue()).isEqualTo("BOOKED");
            assertThat(row.getCell(11).getStringCellValue()).isEqualTo("EVER GIVEN");
            assertThat(row.getCell(17).getStringCellValue()).isEqualTo("40HC");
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

        byte[] bytes = service.export(1L, null, null, null);

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(1);
        }
    }

    @Test
    void exportIllegalFormat_throwsParamInvalid_withoutQuerying() {
        assertThatThrownBy(() -> service.export(1L, null, null, "doc"))
                .isInstanceOf(BookingException.class);
        verify(delegate, never()).list(any(), any(), any());
    }

    @Test
    void exportRowWithNullFields_rendersBlankCells() throws Exception {
        BookingDtos.View sparse = new BookingDtos.View(
                2L, "BK-2026-0002", null, null, "PENDING", null, null, null,
                null, null, null, null, null, null, null, null, null, null, List.of(),
                null, null, null, null, null, null
        );
        when(delegate.list(1L, null, null)).thenReturn(List.of(sparse));

        byte[] bytes = service.export(1L, null, null, "xlsx");

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var row = wb.getSheetAt(0).getRow(1);
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("BK-2026-0002");
            assertThat(row.getCell(2).getStringCellValue()).isEmpty();
        }
    }
}
