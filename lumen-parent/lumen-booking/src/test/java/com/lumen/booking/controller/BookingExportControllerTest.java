package com.lumen.booking.controller;

import com.lumen.booking.service.BookingExportService;
import com.lumen.booking.service.BookingService;
import com.lumen.common.tenant.TenantContext;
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

/** 4.31-T2 — 订舱导出端点：租户透传 + 下载头。 */
@ExtendWith(MockitoExtension.class)
class BookingExportControllerTest {

    @Mock private BookingService bookingService;
    @Mock private BookingExportService exportService;

    private BookingController controller;

    @BeforeEach
    void setUp() {
        TenantContext.set(1L);
        controller = new BookingController(bookingService, exportService);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void export_returnsPdfWithDownloadHeaders() {
        byte[] body = "%PDF-mock".getBytes(StandardCharsets.ISO_8859_1);
        when(exportService.export(1L, "BOOKED", 11L, "pdf")).thenReturn(body);

        ResponseEntity<byte[]> resp = controller.export("BOOKED", 11L, "pdf");

        verify(exportService).export(1L, "BOOKED", 11L, "pdf");
        assertThat(resp.getStatusCode().value()).isEqualTo(200);
        assertThat(resp.getBody()).isEqualTo(body);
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
