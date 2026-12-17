package com.lumen.order.service;

import com.lumen.order.dto.OrderView;
import com.lumen.order.error.OrderErrorCode;
import com.lumen.order.exception.OrderException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 4.29-T1 — 委托单导出服务：按筛选取 listForExport、映射列、xlsx/pdf、非法格式。 */
class OrderExportServiceTest {

    private OrderService delegate;
    private OrderExportService service;

    @BeforeEach
    void setUp() {
        delegate = Mockito.mock(OrderService.class);
        service = new OrderExportService(delegate);
    }

    private OrderView view() {
        return new OrderView(1L, "DO-2026-0001", 7L, "OCEAN_FCL", "EXPORT", "FOB", "D2D",
                "上海", "洛杉矶", new BigDecimal("10"), new BigDecimal("1200"),
                new BigDecimal("3.5"), "CONFIRMED", "USD",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 20),
                LocalDateTime.of(2026, 11, 1, 8, 0));
    }

    @Test
    void exportXlsx_usesListForExportWithFilters_andWritesColumns() throws Exception {
        when(delegate.listForExport("CONFIRMED", 7L, "DO", "OCEAN_FCL"))
                .thenReturn(List.of(view()));

        byte[] bytes = service.export("CONFIRMED", 7L, "DO", "OCEAN_FCL", "xlsx");

        verify(delegate).listForExport("CONFIRMED", 7L, "DO", "OCEAN_FCL");
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var row = wb.getSheetAt(0).getRow(1);
            assertThat(row.getCell(0).getStringCellValue()).isEqualTo("1");
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("DO-2026-0001");
            assertThat(row.getCell(3).getStringCellValue()).isEqualTo("OCEAN_FCL");
        }
    }

    @Test
    void exportPdf_producesPdfBytes() {
        when(delegate.listForExport(null, null, null, null)).thenReturn(List.of(view()));

        byte[] bytes = service.export(null, null, null, null, "pdf");

        assertThat(bytes.length).isGreaterThan(500);
        assertThat(new String(bytes, 0, 5, java.nio.charset.StandardCharsets.ISO_8859_1))
                .isEqualTo("%PDF-");
    }

    @Test
    void exportBlankFormat_defaultsToXlsx() throws Exception {
        when(delegate.listForExport(null, null, null, null)).thenReturn(List.of(view()));

        byte[] bytes = service.export(null, null, null, null, "  ");

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(1);
        }
    }

    @Test
    void exportIllegalFormat_throwsEnumInvalid_withoutQuery() {
        assertThatThrownBy(() -> service.export(null, null, null, null, "doc"))
                .isInstanceOf(OrderException.class)
                .extracting("errorCode").isEqualTo(OrderErrorCode.ENUM_VALUE_INVALID);
        verify(delegate, never()).listForExport(any(), any(), any(), any());
    }

    @Test
    void exportEmptyRows_stillWritesHeader() throws Exception {
        when(delegate.listForExport(null, null, null, null)).thenReturn(List.of());

        byte[] bytes = service.export(null, null, null, null, "xlsx");

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            assertThat(wb.getSheetAt(0).getLastRowNum()).isEqualTo(0);
        }
    }
}
