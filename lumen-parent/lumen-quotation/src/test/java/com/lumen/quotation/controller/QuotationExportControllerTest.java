package com.lumen.quotation.controller;

import com.lumen.common.tenant.TenantContext;
import com.lumen.quotation.service.InquiryExportService;
import com.lumen.quotation.service.InquiryService;
import com.lumen.quotation.service.QuotationExportService;
import com.lumen.quotation.service.QuotationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 4.30-T2 — 询价/报价导出端点：租户上下文透传 + 下载头（Content-Type/文件名/长度）。 */
@ExtendWith(MockitoExtension.class)
class QuotationExportControllerTest {

    @Mock private InquiryService inquiryService;
    @Mock private InquiryExportService inquiryExportService;
    @Mock private QuotationService quotationService;
    @Mock private QuotationExportService quotationExportService;

    private InquiryController inquiryController;
    private QuotationController quotationController;

    @BeforeEach
    void setUp() {
        TenantContext.set(1L);
        inquiryController = new InquiryController(inquiryService, inquiryExportService);
        quotationController = new QuotationController(quotationService, quotationExportService);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void inquiryExport_returnsPdfWithDownloadHeaders() {
        byte[] body = "%PDF-mock".getBytes(StandardCharsets.ISO_8859_1);
        when(inquiryExportService.export(1L, "SENT", 7L, "pdf")).thenReturn(body);

        ResponseEntity<byte[]> resp = inquiryController.export("SENT", 7L, "pdf");

        verify(inquiryExportService).export(1L, "SENT", 7L, "pdf");
        assertThat(resp.getStatusCode().value()).isEqualTo(200);
        assertThat(resp.getBody()).isEqualTo(body);
        assertThat(resp.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PDF);
        assertThat(resp.getHeaders().getContentDisposition().getFilename()).endsWith(".pdf");
        assertThat(resp.getHeaders().getContentLength()).isEqualTo(body.length);
    }

    @Test
    void quotationExport_defaultsToXlsx() {
        byte[] body = "xlsx-mock".getBytes(StandardCharsets.ISO_8859_1);
        when(quotationExportService.export(1L, null, null, "xlsx")).thenReturn(body);

        ResponseEntity<byte[]> resp = quotationController.export(null, null, "xlsx");

        verify(quotationExportService).export(1L, null, null, "xlsx");
        assertThat(resp.getHeaders().getContentType()).isEqualTo(MediaType.parseMediaType(
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
        assertThat(resp.getHeaders().getContentDisposition().getFilename()).endsWith(".xlsx");
    }
}
