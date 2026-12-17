package com.lumen.reverse.controller;

import com.lumen.common.api.R;
import com.lumen.common.tenant.TenantContext;
import com.lumen.reverse.ReverseErrorCode;
import com.lumen.reverse.ReverseException;
import com.lumen.reverse.dto.ReverseDtos;
import com.lumen.reverse.service.ReturnClosureService;
import com.lumen.reverse.service.ReverseExportService;
import com.lumen.reverse.service.ReturnOrderService;
import com.lumen.reverse.service.ReturnRequestService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/** 管理端逆向物流接口：申请/审批/下发/收货/质检/处置/退费/关单 + 查询. */
@RestController
@RequestMapping("/api/v1/reverse")
@RequiredArgsConstructor
public class ReverseController {
    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private static final DateTimeFormatter FILE_TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final ReturnRequestService requestService;
    private final ReturnOrderService orderService;
    private final ReturnClosureService closureService;
    private final ReverseExportService exportService;

    @PostMapping("/requests")
    @PreAuthorize("hasAuthority('reverse:request')")
    public R<ReverseDtos.RequestView> create(@Valid @RequestBody ReverseDtos.CreateRequest body) {
        return R.ok(requestService.create(tenant(), body));
    }

    @GetMapping("/requests/{id}")
    @PreAuthorize("hasAuthority('reverse:view')")
    public R<ReverseDtos.RequestView> getRequest(@PathVariable Long id) {
        return R.ok(requestService.get(tenant(), id));
    }

    @GetMapping("/requests")
    @PreAuthorize("hasAuthority('reverse:view')")
    public R<List<ReverseDtos.RequestView>> listRequests(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long customerId) {
        return R.ok(requestService.list(tenant(), status, customerId));
    }

    /** 导出退货申请当前筛选结果为 xlsx / pdf（4.33）。字面量段 `/requests/export` 优先于 `/{id}`。 */
    @GetMapping("/requests/export")
    @PreAuthorize("hasAuthority('reverse:view')")
    public ResponseEntity<byte[]> exportRequests(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long customerId,
            @RequestParam(required = false, defaultValue = "xlsx") String format) {
        byte[] body = exportService.exportRequests(tenant(), status, customerId, format);
        return download(body, "退货申请", format);
    }

    @PostMapping("/requests/{id}/submit")
    @PreAuthorize("hasAuthority('reverse:request')")
    public R<ReverseDtos.RequestView> submit(@PathVariable Long id) {
        return R.ok(requestService.submit(tenant(), id));
    }

    @PostMapping("/requests/{id}/approve")
    @PreAuthorize("hasAuthority('reverse:approve')")
    public R<ReverseDtos.RequestView> approve(@PathVariable Long id,
                                              @Valid @RequestBody ReverseDtos.DecisionRequest body) {
        return R.ok(requestService.approve(tenant(), id, body));
    }

    @PostMapping("/requests/{id}/reject")
    @PreAuthorize("hasAuthority('reverse:approve')")
    public R<ReverseDtos.RequestView> reject(@PathVariable Long id,
                                             @Valid @RequestBody ReverseDtos.DecisionRequest body) {
        return R.ok(requestService.reject(tenant(), id, body));
    }

    @PostMapping("/requests/{id}/dispatch")
    @PreAuthorize("hasAuthority('reverse:request')")
    public R<ReverseDtos.OrderView> dispatch(@PathVariable Long id) {
        requestService.dispatch(tenant(), id);
        return R.ok(orderService.generate(tenant(), id));
    }

    @PostMapping("/orders/{id}/receive")
    @PreAuthorize("hasAuthority('reverse:receive')")
    public R<ReverseDtos.OrderView> receive(@PathVariable Long id,
                                            @Valid @RequestBody ReverseDtos.ReceiveRequest body) {
        ReverseDtos.OrderView view = orderService.receive(tenant(), id, body);
        requestService.markReceived(tenant(), view.requestRef());
        return R.ok(view);
    }

    @PostMapping("/orders/{id}/inspect")
    @PreAuthorize("hasAuthority('reverse:dispose')")
    public R<ReverseDtos.OrderView> inspect(@PathVariable Long id,
                                            @RequestBody(required = false) Map<String, Object> body) {
        Long inspectedBy = body == null || body.get("inspectedBy") == null
                ? null : Long.valueOf(String.valueOf(body.get("inspectedBy")));
        ReverseDtos.OrderView view = orderService.inspect(tenant(), id, inspectedBy);
        requestService.markInspecting(tenant(), view.requestRef());
        return R.ok(view);
    }

    @PostMapping("/orders/{id}/dispose")
    @PreAuthorize("hasAuthority('reverse:dispose')")
    public R<ReverseDtos.OrderView> dispose(@PathVariable Long id,
                                            @Valid @RequestBody ReverseDtos.DisposeRequest body) {
        ReverseDtos.OrderView view = orderService.dispose(tenant(), id, body);
        requestService.markProcessed(tenant(), view.requestRef());
        return R.ok(view);
    }

    @PostMapping("/requests/{id}/refund")
    @PreAuthorize("hasAuthority('reverse:dispose')")
    public R<ReverseDtos.RequestView> refund(@PathVariable Long id,
                                             @Valid @RequestBody ReverseDtos.RefundRequest body) {
        return R.ok(closureService.refund(tenant(), id, body.amount()));
    }

    @PostMapping("/requests/{id}/close")
    @PreAuthorize("hasAuthority('reverse:dispose')")
    public R<ReverseDtos.RequestView> close(@PathVariable Long id) {
        return R.ok(closureService.close(tenant(), id));
    }

    @PostMapping("/requests/{id}/reject-shipment")
    @PreAuthorize("hasAuthority('reverse:receive')")
    public R<Void> rejectShipment(@PathVariable Long id,
                                  @RequestBody(required = false) Map<String, Object> body) {
        closureService.onReject(tenant(), id, body == null || body.get("reason") == null
                ? null : String.valueOf(body.get("reason")));
        return R.ok(null);
    }

    @PostMapping("/orders/{id}/close")
    @PreAuthorize("hasAuthority('reverse:dispose')")
    public R<ReverseDtos.OrderView> closeOrder(@PathVariable Long id) {
        return R.ok(orderService.close(tenant(), id));
    }

    @GetMapping("/orders/{id}")
    @PreAuthorize("hasAuthority('reverse:view')")
    public R<ReverseDtos.OrderView> getOrder(@PathVariable Long id) {
        return R.ok(orderService.get(tenant(), id));
    }

    @GetMapping("/orders/{id}/items")
    @PreAuthorize("hasAuthority('reverse:view')")
    public R<List<ReverseDtos.ItemView>> items(@PathVariable Long id) {
        return R.ok(orderService.get(tenant(), id).items());
    }

    @GetMapping("/orders/{id}/inspections")
    @PreAuthorize("hasAuthority('reverse:view')")
    public R<List<ReverseDtos.InspectionView>> inspections(@PathVariable Long id) {
        return R.ok(orderService.inspections(tenant(), id));
    }

    @GetMapping("/orders")
    @PreAuthorize("hasAuthority('reverse:view')")
    public R<List<ReverseDtos.OrderView>> listOrders(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long requestId) {
        return R.ok(orderService.list(tenant(), status, requestId));
    }

    /** 导出逆向单当前筛选结果为 xlsx / pdf（4.33）。字面量段 `/orders/export` 优先于 `/{id}`。 */
    @GetMapping("/orders/export")
    @PreAuthorize("hasAuthority('reverse:view')")
    public ResponseEntity<byte[]> exportOrders(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long requestId,
            @RequestParam(required = false, defaultValue = "xlsx") String format) {
        byte[] body = exportService.exportOrders(tenant(), status, requestId, format);
        return download(body, "逆向单", format);
    }

    private static ResponseEntity<byte[]> download(byte[] body, String name, String format) {
        String ext = "pdf".equalsIgnoreCase(format == null ? "" : format.trim()) ? "pdf" : "xlsx";
        String filename = name + "_" + LocalDateTime.now().format(FILE_TS) + "." + ext;
        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(filename, StandardCharsets.UTF_8).build());
        headers.setContentType("pdf".equals(ext) ? MediaType.APPLICATION_PDF : XLSX);
        headers.setContentLength(body.length);
        return new ResponseEntity<>(body, headers, HttpStatus.OK);
    }

    private static Long tenant() {
        Long t = TenantContext.get();
        if (t == null) throw new ReverseException(ReverseErrorCode.PARAM_INVALID, "缺少租户上下文");
        return t;
    }
}
