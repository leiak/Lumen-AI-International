package com.lumen.segment.controller;

import com.lumen.common.tenant.TenantContext;
import com.lumen.segment.service.HandoverService;
import com.lumen.segment.service.ResponsibilityTraceService;
import com.lumen.segment.service.SegmentExportService;
import com.lumen.segment.service.SegmentMergeService;
import com.lumen.segment.service.SegmentService;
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

/** 4.32-T1 — 运输段导出端点：租户透传 + 下载头。 */
@ExtendWith(MockitoExtension.class)
class SegmentExportControllerTest {

    @Mock private SegmentService segmentService;
    @Mock private HandoverService handoverService;
    @Mock private SegmentMergeService mergeService;
    @Mock private ResponsibilityTraceService traceService;
    @Mock private SegmentExportService exportService;

    private SegmentController controller;

    @BeforeEach
    void setUp() {
        TenantContext.set(1L);
        controller = new SegmentController(segmentService, handoverService, mergeService,
                traceService, exportService);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void export_returnsPdfWithDownloadHeaders() {
        byte[] body = "%PDF-mock".getBytes(StandardCharsets.ISO_8859_1);
        when(exportService.export(1L, "IN_TRANSIT", 11L, "OCEAN", "pdf")).thenReturn(body);

        ResponseEntity<byte[]> resp = controller.export("IN_TRANSIT", 11L, "OCEAN", "pdf");

        verify(exportService).export(1L, "IN_TRANSIT", 11L, "OCEAN", "pdf");
        assertThat(resp.getStatusCode().value()).isEqualTo(200);
        assertThat(resp.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PDF);
        assertThat(resp.getHeaders().getContentDisposition().getFilename()).endsWith(".pdf");
    }

    @Test
    void export_defaultsToXlsx() {
        byte[] body = "xlsx-mock".getBytes(StandardCharsets.ISO_8859_1);
        when(exportService.export(1L, null, null, null, "xlsx")).thenReturn(body);

        ResponseEntity<byte[]> resp = controller.export(null, null, null, "xlsx");

        assertThat(resp.getHeaders().getContentType()).isEqualTo(MediaType.parseMediaType(
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
        assertThat(resp.getHeaders().getContentDisposition().getFilename()).endsWith(".xlsx");
    }
}
