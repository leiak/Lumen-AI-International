package com.lumen.common.export;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import static org.assertj.core.api.Assertions.*;

/** 4.28-T1 — 通用导出工具：xlsx 可被 POI 解析、pdf 是合法字节流、cellText 稳定渲染。 */
class ExportSupportTest {

    @Test
    void xlsx_writesHeadersAndRows_readableByPoi() throws Exception {
        byte[] bytes = ExportSupport.xlsx("报关单",
                List.of("单号", "申报金额"),
                List.of(
                        List.of("DEC-1", new BigDecimal("1234.50")),
                        List.of("DEC-2", new BigDecimal("99.00"))
                ));

        assertThat(bytes).isNotEmpty();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(1);
            assertThat(wb.getSheetName(0)).isEqualTo("报关单");
            Row header = wb.getSheetAt(0).getRow(0);
            assertThat(header.getCell(0).getStringCellValue()).isEqualTo("单号");
            assertThat(header.getCell(1).getStringCellValue()).isEqualTo("申报金额");
            Row r1 = wb.getSheetAt(0).getRow(1);
            assertThat(r1.getCell(0).getStringCellValue()).isEqualTo("DEC-1");
            assertThat(r1.getCell(1).getStringCellValue()).isEqualTo("1234.50");
        }
    }

    @Test
    void pdf_producesValidPdfBytes_withChineseContent() throws Exception {
        byte[] bytes = ExportSupport.pdf("报关单导出",
                List.of("单号", "品名"),
                List.of(List.of("DEC-1", "针织女式上衣")));

        assertThat(bytes.length).isGreaterThan(500);
        assertThat(new String(bytes, 0, 5, java.nio.charset.StandardCharsets.ISO_8859_1))
                .isEqualTo("%PDF-");
    }

    @Test
    void cellText_handlesNullDateAndDecimal() {
        assertThat(ExportSupport.cellText(null)).isEmpty();
        assertThat(ExportSupport.cellText(new BigDecimal("1234.50"))).isEqualTo("1234.50");
        assertThat(ExportSupport.cellText(LocalDate.of(2026, 12, 17))).isEqualTo("2026-12-17");
        assertThat(ExportSupport.cellText(LocalDateTime.of(2026, 12, 17, 9, 30)))
                .isEqualTo("2026-12-17 09:30");
    }

    @Test
    void xlsx_emptyRows_stillWritesHeader() throws Exception {
        byte[] bytes = ExportSupport.xlsx("报关单", List.of("单号"), List.of());

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            assertThat(wb.getSheetAt(0).getRow(0).getCell(0).getStringCellValue()).isEqualTo("单号");
            assertThat(wb.getSheetAt(0).getLastRowNum()).isEqualTo(0);
        }
    }
}
