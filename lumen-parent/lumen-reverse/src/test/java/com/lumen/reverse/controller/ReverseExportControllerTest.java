package com.lumen.reverse.controller;

import com.lumen.common.tenant.TenantContext;
import com.lumen.reverse.service.ReturnClosureService;
import com.lumen.reverse.service.ReturnOrderService;
import com.lumen.reverse.service.ReturnRequestService;
import com.lumen.reverse.service.ReverseExportService;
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

/** 4.33-T1 — 逆向导出端点：申请/单两条路径 + 下载头。 */
@ExtendWith(MockitoExtension.class)
class ReverseExportControllerTest {

    @Mock private ReturnRequestService requestService;
    @Mock private ReturnOrderService orderService;
    @Mock private ReturnClosureService closureService;
    @Mock private ReverseExportService exportService;

    private ReverseController controller;

    @BeforeEach
    void setUp() {
        TenantContext.set(1L);
        controller = new ReverseController(requestService, orderService, closureService, exportService);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void exportRequests_returnsPdfWithDownloadHeaders() {
        byte[] body = "%PDF-mock".getBytes(StandardCharsets.ISO_8859_1);
        when(exportService.exportRequests(1L, "APPROVED", 9L, "pdf")).thenReturn(body);

        ResponseEntity<byte[]> resp = controller.exportRequests("APPROVED", 9L, "pdf");

        verify(exportService).exportRequests(1L, "APPROVED", 9L, "pdf");
        assertThat(resp.getStatusCode().value()).isEqualTo(200);
        assertThat(resp.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PDF);
        assertThat(resp.getHeaders().getContentDisposition().getFilename()).endsWith(".pdf");
    }

    @Test
    void exportOrders_defaultsToXlsx() {
        byte[] body = "xlsx-mock".getBytes(StandardCharsets.ISO_8859_1);
        when(exportService.exportOrders(1L, null, 5L, "xlsx")).thenReturn(body);

        ResponseEntity<byte[]> resp = controller.exportOrders(null, 5L, "xlsx");

        verify(exportService).exportOrders(1L, null, 5L, "xlsx");
        assertThat(resp.getHeaders().getContentType()).isEqualTo(MediaType.parseMediaType(
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
        assertThat(resp.getHeaders().getContentDisposition().getFilename()).endsWith(".xlsx");
    }
}
