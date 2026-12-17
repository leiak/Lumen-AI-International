package com.lumen.reverse.service;

import com.lumen.reverse.ReverseException;
import com.lumen.reverse.dto.ReverseDtos;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 4.33-T1 — 逆向导出服务：退货申请 12 列、逆向单 7 列、xlsx/pdf、非法格式不查库。 */
class ReverseExportServiceTest {

    private ReturnRequestService requestDelegate;
    private ReturnOrderService orderDelegate;
    private ReverseExportService service;

    @BeforeEach
    void setUp() {
        requestDelegate = Mockito.mock(ReturnRequestService.class);
        orderDelegate = Mockito.mock(ReturnOrderService.class);
        service = new ReverseExportService(requestDelegate, orderDelegate);
    }

    private ReverseDtos.RequestView request() {
        return new ReverseDtos.RequestView(
                1L, "RTN-2026-0001", "req-1", 9L, 7L,
                "QUALITY", "破损", new BigDecimal("2"),
                "APPROVED", 4L, 8L, LocalDateTime.of(2026, 12, 14, 10, 0)
        );
    }

    private ReverseDtos.OrderView order() {
        return new ReverseDtos.OrderView(
                8L, "RTO-2026-0001", 5L, "RETURN", "PENDING_RECEIVE",
                new BigDecimal("30"), new BigDecimal("0"), List.of()
        );
    }

    @Test
    void exportRequestsXlsx_usesListWithFilters_andWritesColumns() throws Exception {
        when(requestDelegate.list(1L, "APPROVED", 9L)).thenReturn(List.of(request()));

        byte[] bytes = service.exportRequests(1L, "APPROVED", 9L, "xlsx");

        verify(requestDelegate).list(1L, "APPROVED", 9L);
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var row = wb.getSheetAt(0).getRow(1);
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("RTN-2026-0001");
            assertThat(row.getCell(8).getStringCellValue()).isEqualTo("APPROVED");
            assertThat(row.getCell(11).getStringCellValue()).startsWith("2026-12-14");
        }
    }

    @Test
    void exportRequestsPdf_producesPdfBytes() {
        when(requestDelegate.list(1L, null, null)).thenReturn(List.of(request()));

        byte[] bytes = service.exportRequests(1L, null, null, "pdf");

        assertThat(bytes.length).isGreaterThan(500);
        assertThat(new String(bytes, 0, 5, java.nio.charset.StandardCharsets.ISO_8859_1))
                .isEqualTo("%PDF-");
    }

    @Test
    void exportOrdersXlsx_usesListWithFilters_andWritesColumns() throws Exception {
        when(orderDelegate.list(1L, "PENDING_RECEIVE", 5L)).thenReturn(List.of(order()));

        byte[] bytes = service.exportOrders(1L, "PENDING_RECEIVE", 5L, "xlsx");

        verify(orderDelegate).list(1L, "PENDING_RECEIVE", 5L);
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var row = wb.getSheetAt(0).getRow(1);
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("RTO-2026-0001");
            assertThat(row.getCell(4).getStringCellValue()).isEqualTo("PENDING_RECEIVE");
            assertThat(row.getCell(5).getStringCellValue()).isEqualTo("30");
        }
    }

    @Test
    void exportOrdersIllegalFormat_throwsParamInvalid_withoutQuerying() {
        assertThatThrownBy(() -> service.exportOrders(1L, null, null, "doc"))
                .isInstanceOf(ReverseException.class);
        verify(orderDelegate, never()).list(any(), any(), any());
    }

    @Test
    void exportRequestsIllegalFormat_throwsParamInvalid_withoutQuerying() {
        assertThatThrownBy(() -> service.exportRequests(1L, null, null, "doc"))
                .isInstanceOf(ReverseException.class);
        verify(requestDelegate, never()).list(any(), any(), any());
    }

    @Test
    void exportRequestsBlankFormat_defaultsToXlsx() throws Exception {
        when(requestDelegate.list(1L, null, null)).thenReturn(List.of(request()));

        byte[] bytes = service.exportRequests(1L, null, null, "");

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(1);
        }
    }

    @Test
    void exportRequestsRowWithNullFields_rendersBlankCells() throws Exception {
        ReverseDtos.RequestView sparse = new ReverseDtos.RequestView(
                2L, "RTN-2026-0002", null, null, null,
                "QUALITY", null, null, "DRAFT", null, null, null
        );
        when(requestDelegate.list(1L, null, null)).thenReturn(List.of(sparse));

        byte[] bytes = service.exportRequests(1L, null, null, "xlsx");

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var row = wb.getSheetAt(0).getRow(1);
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("RTN-2026-0002");
            assertThat(row.getCell(3).getStringCellValue()).isEmpty();
        }
    }
}
