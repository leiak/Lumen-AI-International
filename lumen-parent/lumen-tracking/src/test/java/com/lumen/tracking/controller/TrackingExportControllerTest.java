package com.lumen.tracking.controller;

import com.lumen.common.tenant.TenantContext;
import com.lumen.tracking.service.ExceptionService;
import com.lumen.tracking.service.TrackingExportService;
import com.lumen.tracking.service.TrackingIngestService;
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

/** 4.34-T1 — 跟踪事件/异常导出端点：租户透传 + 下载头。 */
@ExtendWith(MockitoExtension.class)
class TrackingExportControllerTest {

    @Mock private TrackingIngestService ingestService;
    @Mock private ExceptionService exceptionService;
    @Mock private TrackingExportService exportService;

    private TrackingController trackingController;
    private ExceptionController exceptionController;

    @BeforeEach
    void setUp() {
        TenantContext.set(1L);
        trackingController = new TrackingController(ingestService, exportService);
        exceptionController = new ExceptionController(exceptionService, exportService);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void exportEvents_returnsPdfWithDownloadHeaders() {
        byte[] body = "%PDF-mock".getBytes(StandardCharsets.ISO_8859_1);
        when(exportService.exportEvents(1L, 11L, "PUBLISHED", "pdf")).thenReturn(body);

        ResponseEntity<byte[]> resp = trackingController.export(11L, "PUBLISHED", "pdf");

        verify(exportService).exportEvents(1L, 11L, "PUBLISHED", "pdf");
        assertThat(resp.getStatusCode().value()).isEqualTo(200);
        assertThat(resp.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PDF);
        assertThat(resp.getHeaders().getContentDisposition().getFilename()).endsWith(".pdf");
    }

    @Test
    void exportExceptions_defaultsToXlsx() {
        byte[] body = "xlsx-mock".getBytes(StandardCharsets.ISO_8859_1);
        when(exportService.exportExceptions(1L, "PROCESSING", "HIGH", "xlsx")).thenReturn(body);

        ResponseEntity<byte[]> resp = exceptionController.export("PROCESSING", "HIGH", "xlsx");

        verify(exportService).exportExceptions(1L, "PROCESSING", "HIGH", "xlsx");
        assertThat(resp.getHeaders().getContentType()).isEqualTo(MediaType.parseMediaType(
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
        assertThat(resp.getHeaders().getContentDisposition().getFilename()).endsWith(".xlsx");
    }
}
