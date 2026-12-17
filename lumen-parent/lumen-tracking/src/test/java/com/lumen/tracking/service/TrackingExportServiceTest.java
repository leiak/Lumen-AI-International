package com.lumen.tracking.service;

import com.lumen.tracking.TrackingException;
import com.lumen.tracking.dto.TrackingDtos;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 4.34-T1 — 跟踪导出服务：事件 11 列、异常 18 列、xlsx/pdf、非法格式不查库。 */
class TrackingExportServiceTest {

    private TrackingIngestService eventDelegate;
    private ExceptionService exceptionDelegate;
    private TrackingExportService service;

    @BeforeEach
    void setUp() {
        eventDelegate = Mockito.mock(TrackingIngestService.class);
        exceptionDelegate = Mockito.mock(ExceptionService.class);
        service = new TrackingExportService(eventDelegate, exceptionDelegate);
    }

    private TrackingDtos.EventView event() {
        return new TrackingDtos.EventView(
                1L, "EVT-2026-0001", 11L, "bk-1", "GATE_OUT", "DEPARTED",
                LocalDateTime.of(2026, 12, 17, 9, 30), "PUBLISHED", "M1", "已离港", null
        );
    }

    private TrackingDtos.ExceptionView exception() {
        return new TrackingDtos.ExceptionView(
                1L, "EXC-2026-0001", 11L, "DELAY", "HIGH", "PROCESSING", 1,
                LocalDateTime.of(2026, 12, 17, 10, 0), LocalDateTime.of(2026, 12, 17, 10, 30),
                LocalDateTime.of(2026, 12, 18, 10, 0), null, null,
                "延误 2 天", "承运人", "天气", null, 5L, null
        );
    }

    @Test
    void exportEventsXlsx_usesListWithFilters_andWritesColumns() throws Exception {
        when(eventDelegate.list(1L, 11L, "PUBLISHED")).thenReturn(List.of(event()));

        byte[] bytes = service.exportEvents(1L, 11L, "PUBLISHED", "xlsx");

        verify(eventDelegate).list(1L, 11L, "PUBLISHED");
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var row = wb.getSheetAt(0).getRow(1);
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("EVT-2026-0001");
            assertThat(row.getCell(7).getStringCellValue()).isEqualTo("PUBLISHED");
            assertThat(row.getCell(9).getStringCellValue()).isEqualTo("已离港");
        }
    }

    @Test
    void exportEventsPdf_producesPdfBytes() {
        when(eventDelegate.list(1L, null, null)).thenReturn(List.of(event()));

        byte[] bytes = service.exportEvents(1L, null, null, "pdf");

        assertThat(bytes.length).isGreaterThan(500);
        assertThat(new String(bytes, 0, 5, java.nio.charset.StandardCharsets.ISO_8859_1))
                .isEqualTo("%PDF-");
    }

    @Test
    void exportExceptionsXlsx_usesListWithFilters_andWritesColumns() throws Exception {
        when(exceptionDelegate.list(1L, "PROCESSING", "HIGH")).thenReturn(List.of(exception()));

        byte[] bytes = service.exportExceptions(1L, "PROCESSING", "HIGH", "xlsx");

        verify(exceptionDelegate).list(1L, "PROCESSING", "HIGH");
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var row = wb.getSheetAt(0).getRow(1);
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("EXC-2026-0001");
            assertThat(row.getCell(4).getStringCellValue()).isEqualTo("HIGH");
            assertThat(row.getCell(5).getStringCellValue()).isEqualTo("PROCESSING");
        }
    }

    @Test
    void exportExceptionsIllegalFormat_throwsParamInvalid_withoutQuerying() {
        assertThatThrownBy(() -> service.exportExceptions(1L, null, null, "doc"))
                .isInstanceOf(TrackingException.class);
        verify(exceptionDelegate, never()).list(any(), any(), any());
    }

    @Test
    void exportEventsIllegalFormat_throwsParamInvalid_withoutQuerying() {
        assertThatThrownBy(() -> service.exportEvents(1L, null, null, "doc"))
                .isInstanceOf(TrackingException.class);
        verify(eventDelegate, never()).list(any(), any(), any());
    }

    @Test
    void exportEventsBlankFormat_defaultsToXlsx() throws Exception {
        when(eventDelegate.list(1L, null, null)).thenReturn(List.of(event()));

        byte[] bytes = service.exportEvents(1L, null, null, "  ");

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(1);
        }
    }

    @Test
    void exportExceptionsRowWithNullFields_rendersBlankCells() throws Exception {
        TrackingDtos.ExceptionView sparse = new TrackingDtos.ExceptionView(
                2L, "EXC-2026-0002", 11L, "DELAY", "LOW", "PENDING", 0,
                null, null, null, null, null, null, null, null, null, null, null
        );
        when(exceptionDelegate.list(1L, null, null)).thenReturn(List.of(sparse));

        byte[] bytes = service.exportExceptions(1L, null, null, "xlsx");

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var row = wb.getSheetAt(0).getRow(1);
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("EXC-2026-0002");
            assertThat(row.getCell(7).getStringCellValue()).isEmpty();
        }
    }
}
