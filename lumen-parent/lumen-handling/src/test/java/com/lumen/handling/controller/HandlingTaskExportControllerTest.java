package com.lumen.handling.controller;

import com.lumen.common.tenant.TenantContext;
import com.lumen.handling.service.DirectLoadPolicy;
import com.lumen.handling.service.HandlingOrderService;
import com.lumen.handling.service.HandlingResourceService;
import com.lumen.handling.service.HandlingTaskExportService;
import com.lumen.handling.service.TransitHubService;
import com.lumen.handling.service.TransshipmentService;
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

/** 4.32-T2 — 转运任务导出端点：租户透传 + 下载头。 */
@ExtendWith(MockitoExtension.class)
class HandlingTaskExportControllerTest {

    @Mock private TransshipmentService transshipmentService;
    @Mock private HandlingOrderService orderService;
    @Mock private HandlingResourceService resourceService;
    @Mock private TransitHubService hubService;
    @Mock private DirectLoadPolicy directLoadPolicy;
    @Mock private HandlingTaskExportService exportService;

    private HandlingController controller;

    @BeforeEach
    void setUp() {
        TenantContext.set(1L);
        controller = new HandlingController(transshipmentService, orderService, resourceService,
                hubService, directLoadPolicy, exportService);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void export_returnsPdfWithDownloadHeaders() {
        byte[] body = "%PDF-mock".getBytes(StandardCharsets.ISO_8859_1);
        when(exportService.export(1L, "IN_PROGRESS", 11L, "pdf")).thenReturn(body);

        ResponseEntity<byte[]> resp = controller.export("IN_PROGRESS", 11L, "pdf");

        verify(exportService).export(1L, "IN_PROGRESS", 11L, "pdf");
        assertThat(resp.getStatusCode().value()).isEqualTo(200);
        assertThat(resp.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PDF);
        assertThat(resp.getHeaders().getContentDisposition().getFilename()).endsWith(".pdf");
    }

    @Test
    void export_defaultsToXlsx() {
        byte[] body = "xlsx-mock".getBytes(StandardCharsets.ISO_8859_1);
        when(exportService.export(1L, null, null, "xlsx")).thenReturn(body);

        ResponseEntity<byte[]> resp = controller.export(null, null, "xlsx");

        assertThat(resp.getHeaders().getContentType()).isEqualTo(MediaType.parseMediaType(
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
        assertThat(resp.getHeaders().getContentDisposition().getFilename()).endsWith(".xlsx");
    }
}
