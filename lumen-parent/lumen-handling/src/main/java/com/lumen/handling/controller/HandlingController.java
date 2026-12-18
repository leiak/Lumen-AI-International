package com.lumen.handling.controller;

import com.lumen.common.api.R;
import com.lumen.common.audit.Audit;
import com.lumen.common.tenant.TenantContext;
import com.lumen.handling.HandlingErrorCode;
import com.lumen.handling.HandlingException;
import com.lumen.handling.dto.HandlingDtos;
import com.lumen.handling.service.DirectLoadPolicy;
import com.lumen.handling.service.HandlingTaskExportService;
import com.lumen.handling.service.HandlingOrderService;
import com.lumen.handling.service.HandlingResourceService;
import com.lumen.handling.service.TransitHubService;
import com.lumen.handling.service.TransshipmentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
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

/** 管理端装卸/换装转运接口. */
@RestController
@RequestMapping("/api/v1/handling")
@RequiredArgsConstructor
public class HandlingController {
    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private static final DateTimeFormatter FILE_TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final TransshipmentService transshipmentService;
    private final HandlingOrderService orderService;
    private final HandlingResourceService resourceService;
    private final TransitHubService hubService;
    private final DirectLoadPolicy directLoadPolicy;
    private final HandlingTaskExportService exportService;

    @PostMapping("/tasks")
    @PreAuthorize("hasAuthority('handling:create')")
    public R<HandlingDtos.TaskView> createTask(@Valid @RequestBody HandlingDtos.CreateTaskRequest body) {
        return R.ok(transshipmentService.create(tenant(), body));
    }

    @GetMapping("/tasks/{id}")
    @PreAuthorize("hasAuthority('handling:view')")
    public R<HandlingDtos.TaskView> getTask(@PathVariable Long id) {
        return R.ok(transshipmentService.get(tenant(), id));
    }

    @GetMapping("/tasks/orders/{orderId}")
    @PreAuthorize("hasAuthority('handling:view')")
    public R<List<HandlingDtos.TaskView>> tasksByOrder(@PathVariable Long orderId) {
        return R.ok(transshipmentService.listByOrder(tenant(), orderId));
    }

    @GetMapping("/tasks")
    @PreAuthorize("hasAuthority('handling:view')")
    public R<List<HandlingDtos.TaskView>> listTasks(
            @org.springframework.web.bind.annotation.RequestParam(required = false) String status,
            @org.springframework.web.bind.annotation.RequestParam(required = false) Long orderId) {
        return R.ok(transshipmentService.list(tenant(), status, orderId));
    }

    /**
     * 导出当前筛选结果为 xlsx / pdf（4.32）。字面量段 {@code /tasks/export} 优先于
     * {@code /tasks/{id}}；对应页面 {@code pages/Handling/List.tsx}（转运任务列表）。
     */
    @GetMapping("/tasks/export")
    @PreAuthorize("hasAuthority('handling:view')")
    public ResponseEntity<byte[]> export(
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "orderId", required = false) Long orderId,
            @RequestParam(name = "format", defaultValue = "xlsx") String format) {
        byte[] body = exportService.export(tenant(), status, orderId, format);
        String ext = "pdf".equalsIgnoreCase(format == null ? "" : format.trim()) ? "pdf" : "xlsx";
        String filename = "转运任务_" + LocalDateTime.now().format(FILE_TS) + "." + ext;
        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(filename, StandardCharsets.UTF_8).build());
        headers.setContentType("pdf".equals(ext) ? MediaType.APPLICATION_PDF : XLSX);
        headers.setContentLength(body.length);
        return new ResponseEntity<>(body, headers, HttpStatus.OK);
    }

    @PostMapping("/tasks/{id}/advance")
    @PreAuthorize("hasAuthority('handling:advance')")
    public R<HandlingDtos.TaskView> advance(@PathVariable Long id,
                                            @RequestBody HandlingDtos.AdvanceRequest body) {
        return R.ok(transshipmentService.advance(tenant(), id, body));
    }

    @GetMapping("/tasks/{id}/strategy")
    @PreAuthorize("hasAuthority('handling:view')")
    public R<HandlingDtos.LoadStrategyView> strategy(@PathVariable Long id) {
        HandlingDtos.TaskView task = transshipmentService.get(tenant(), id);
        HandlingDtos.HubView hub = task.transitHubId() == null ? null : hubService.get(tenant(), task.transitHubId());
        return R.ok(directLoadPolicy.decide(task, hub));
    }

    @GetMapping("/orders")
    @PreAuthorize("hasAuthority('handling:view')")
    public R<List<HandlingDtos.OrderView>> listOrders(
            @org.springframework.web.bind.annotation.RequestParam(required = false) String status,
            @org.springframework.web.bind.annotation.RequestParam(required = false) Long taskId) {
        return R.ok(orderService.list(tenant(), status, taskId));
    }

    @PostMapping("/orders")
    @PreAuthorize("hasAuthority('handling:order')")
    public R<HandlingDtos.OrderView> createOrder(@Valid @RequestBody HandlingDtos.CreateOrderRequest body) {
        return R.ok(orderService.create(tenant(), body));
    }

    @PostMapping("/orders/{id}/start")
    @PreAuthorize("hasAuthority('handling:order')")
    public R<HandlingDtos.OrderView> startOrder(@PathVariable Long id) {
        return R.ok(orderService.start(tenant(), id));
    }

    @PostMapping("/orders/{id}/complete")
    @PreAuthorize("hasAuthority('handling:order')")
    public R<HandlingDtos.OrderView> completeOrder(@PathVariable Long id) {
        return R.ok(orderService.complete(tenant(), id));
    }

    @PostMapping("/orders/{id}/exception")
    @PreAuthorize("hasAuthority('handling:order')")
    public R<HandlingDtos.OrderView> exceptionOrder(@PathVariable Long id,
                                                    @RequestBody(required = false) Map<String, Object> body) {
        return R.ok(orderService.exception(tenant(), id, str(body, "reason")));
    }

    @PostMapping("/resources/occupy")
    @PreAuthorize("hasAuthority('handling:resource')")
    public R<HandlingDtos.ResourceView> occupy(@Valid @RequestBody HandlingDtos.OccupyRequest body) {
        return R.ok(resourceService.occupy(tenant(), body));
    }

    @PostMapping("/resources/{id}/release")
    @PreAuthorize("hasAuthority('handling:resource')")
    public R<HandlingDtos.ResourceView> release(@PathVariable Long id,
                                                @RequestBody(required = false) Map<String, Object> body) {
        return R.ok(resourceService.release(tenant(), id, str(body, "requestId")));
    }

    @GetMapping("/resources/available")
    @PreAuthorize("hasAuthority('handling:resource')")
    public R<List<HandlingDtos.ResourceView>> availableResources(@org.springframework.web.bind.annotation.RequestParam(required = false) Long hubId) {
        return R.ok(resourceService.availableByHub(tenant(), hubId));
    }

    @GetMapping("/hubs")
    @PreAuthorize("hasAuthority('handling:view')")
    public R<List<HandlingDtos.HubView>> hubs() {
        return R.ok(hubService.list(tenant()));
    }

    @GetMapping("/hubs/available")
    @PreAuthorize("hasAuthority('handling:view')")
    public R<List<HandlingDtos.HubView>> availableHubs() {
        return R.ok(hubService.available(tenant()));
    }

    // ---------------- 4.42 枢纽 / 资源 CRUD（字面量段优先于 {id} 段） ----------------

    @GetMapping("/hubs/{id}")
    @PreAuthorize("hasAuthority('handling:view')")
    public R<HandlingDtos.HubView> getHub(@PathVariable Long id) {
        return R.ok(hubService.get(tenant(), id));
    }

    @PostMapping("/hubs")
    @PreAuthorize("hasAuthority('handling:hub:manage')")
    @Audit(action = "create", resource = "handling_hub")
    public R<HandlingDtos.HubView> createHub(@Valid @RequestBody HandlingDtos.HubUpsertRequest body) {
        return R.ok(hubService.create(tenant(), body));
    }

    @PutMapping("/hubs/{id}")
    @PreAuthorize("hasAuthority('handling:hub:manage')")
    @Audit(action = "update", resource = "handling_hub")
    public R<HandlingDtos.HubView> updateHub(@PathVariable Long id,
                                             @Valid @RequestBody HandlingDtos.HubUpsertRequest body) {
        return R.ok(hubService.update(tenant(), id, body));
    }

    @DeleteMapping("/hubs/{id}")
    @PreAuthorize("hasAuthority('handling:hub:manage')")
    @Audit(action = "delete", resource = "handling_hub")
    public R<Void> deleteHub(@PathVariable Long id) {
        hubService.delete(tenant(), id);
        return R.ok(null);
    }

    /** 4.42 全量资源列表：不限制 IDLE，可按枢纽与状态筛选。 */
    @GetMapping("/resources")
    @PreAuthorize("hasAuthority('handling:view')")
    public R<List<HandlingDtos.ResourceView>> listResources(
            @RequestParam(required = false) Long hubId,
            @RequestParam(required = false) String status) {
        return R.ok(resourceService.list(tenant(), hubId, status));
    }

    @GetMapping("/resources/{id}")
    @PreAuthorize("hasAuthority('handling:view')")
    public R<HandlingDtos.ResourceView> getResource(@PathVariable Long id) {
        return R.ok(resourceService.get(tenant(), id));
    }

    @PostMapping("/resources")
    @PreAuthorize("hasAuthority('handling:resource:manage')")
    @Audit(action = "create", resource = "handling_resource")
    public R<HandlingDtos.ResourceView> createResource(@Valid @RequestBody HandlingDtos.ResourceUpsertRequest body) {
        return R.ok(resourceService.create(tenant(), body));
    }

    @PutMapping("/resources/{id}")
    @PreAuthorize("hasAuthority('handling:resource:manage')")
    @Audit(action = "update", resource = "handling_resource")
    public R<HandlingDtos.ResourceView> updateResource(@PathVariable Long id,
                                                       @Valid @RequestBody HandlingDtos.ResourceUpsertRequest body) {
        return R.ok(resourceService.update(tenant(), id, body));
    }

    @DeleteMapping("/resources/{id}")
    @PreAuthorize("hasAuthority('handling:resource:manage')")
    @Audit(action = "delete", resource = "handling_resource")
    public R<Void> deleteResource(@PathVariable Long id) {
        resourceService.delete(tenant(), id);
        return R.ok(null);
    }

    private static Long tenant() {
        Long t = TenantContext.get();
        if (t == null) throw new HandlingException(HandlingErrorCode.PARAM_INVALID, "缺少租户上下文");
        return t;
    }

    private static String str(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) return null;
        return String.valueOf(body.get(key));
    }
}
