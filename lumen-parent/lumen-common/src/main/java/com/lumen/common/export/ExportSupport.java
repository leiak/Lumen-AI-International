package com.lumen.common.export;

import com.itextpdf.text.BaseColor;
import com.itextpdf.text.Document;
import com.itextpdf.text.Element;
import com.itextpdf.text.Font;
import com.itextpdf.text.PageSize;
import com.itextpdf.text.Phrase;
import com.itextpdf.text.pdf.BaseFont;
import com.itextpdf.text.pdf.PdfPCell;
import com.itextpdf.text.pdf.PdfPTable;
import com.itextpdf.text.pdf.PdfWriter;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 通用导出工具（4.28）：把「表头 + 行」渲染成 xlsx / pdf 字节流。
 *
 * <p><b>无状态静态工具</b>，不依赖 Spring Context，调用方（各业务域 controller）负责：
 * 取数（按当前筛选条件）、映射列、文件名与 Content-Disposition。
 *
 * <p>xlsx 用 POI {@link SXSSFWorkbook} 流式写出（滑动窗口 100 行），大结果集不撑爆内存；
 * pdf 用 itextpdf 5 的 {@link PdfPTable}，并注册 itext-asian 的 {@code STSong-Light}
 * / {@link BaseFont#IDENTITY_H} 中文字体——<b>不注册中文会渲染成空白</b>。
 */
public final class ExportSupport {
    private ExportSupport() {}

    private static final int WINDOW = 100;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    /** xlsx：表头 + 数据行 → 字节流。rows 为空时仍写表头。 */
    public static byte[] xlsx(String sheetName, List<String> headers, List<List<Object>> rows) {
        try (SXSSFWorkbook wb = new SXSSFWorkbook(WINDOW)) {
            Sheet sheet = wb.createSheet(sheetName == null ? "导出" : sheetName);
            CellStyle headerStyle = wb.createCellStyle();
            org.apache.poi.ss.usermodel.Font hf = wb.createFont();
            hf.setBold(true);
            headerStyle.setFont(hf);

            Row header = sheet.createRow(0);
            for (int c = 0; c < headers.size(); c++) {
                Cell cell = header.createCell(c);
                cell.setCellValue(headers.get(c));
                cell.setCellStyle(headerStyle);
            }
            int r = 1;
            for (List<Object> row : rows) {
                Row sheetRow = sheet.createRow(r++);
                for (int c = 0; c < row.size(); c++) {
                    sheetRow.createCell(c).setCellValue(cellText(row.get(c)));
                }
            }
            // SXSSF 流式模式下 autoSizeColumn 需要 trackAllColumns（会把所有行留在内存，
            // 与「滑动窗口导出大结果集」的初衷冲突）——改用固定列宽，稳定且省内存。
            for (int c = 0; c < headers.size(); c++) {
                sheet.setColumnWidth(c, 16 * 256);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            wb.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new ExportException("生成 xlsx 失败", e);
        }
    }

    /** pdf：标题 + 表头 + 数据行 → 字节流（A4 横向，中文 STSong-Light）。 */
    public static byte[] pdf(String title, List<String> headers, List<List<Object>> rows) {
        try {
            BaseFont cjk = BaseFont.createFont("STSong-Light", "UniGB-UCS2-H", BaseFont.NOT_EMBEDDED);
            Font titleFont = new Font(cjk, 16, Font.BOLD);
            Font headerFont = new Font(cjk, 10, Font.BOLD);
            Font bodyFont = new Font(cjk, 9, Font.NORMAL);

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Document doc = new Document(PageSize.A4.rotate());
            PdfWriter.getInstance(doc, out);
            doc.open();
            if (title != null && !title.isBlank()) {
                com.itextpdf.text.Paragraph p = new com.itextpdf.text.Paragraph(title, titleFont);
                p.setAlignment(Element.ALIGN_CENTER);
                doc.add(p);
                doc.add(new com.itextpdf.text.Paragraph(" "));
            }
            PdfPTable table = new PdfPTable(Math.max(headers.size(), 1));
            table.setWidthPercentage(100);
            for (String h : headers) {
                PdfPCell cell = new PdfPCell(new Phrase(h == null ? "" : h, headerFont));
                cell.setBackgroundColor(BaseColor.LIGHT_GRAY);
                cell.setHorizontalAlignment(Element.ALIGN_CENTER);
                table.addCell(cell);
            }
            for (List<Object> row : rows) {
                for (Object v : row) {
                    table.addCell(new PdfPCell(new Phrase(cellText(v), bodyFont)));
                }
            }
            doc.add(table);
            doc.close();
            return out.toByteArray();
        } catch (Exception e) {
            throw new ExportException("生成 PDF 失败", e);
        }
    }

    /** 单元格稳定渲染：null→空串；BigDecimal→toPlainString；日期/时间→固定格式。 */
    public static String cellText(Object v) {
        if (v == null) return "";
        if (v instanceof BigDecimal d) return d.toPlainString();
        if (v instanceof LocalDateTime t) return t.format(DATE_TIME);
        if (v instanceof LocalDate d) return d.format(DATE);
        return String.valueOf(v);
    }

    /** 导出失败包装成运行时异常，由 controller 的全局异常处理器兜底。 */
    public static class ExportException extends RuntimeException {
        public ExportException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
