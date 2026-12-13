package com.lumen.booking.controller;

import com.lumen.booking.BookingErrorCode;
import com.lumen.booking.BookingException;
import com.lumen.booking.dto.BookingDtos;
import com.lumen.booking.service.BookingService;
import com.lumen.common.api.R;
import com.lumen.common.tenant.TenantContext;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 管理端订舱接口. */
@RestController
@RequestMapping("/api/v1/bookings")
@RequiredArgsConstructor
public class BookingController {
    private final BookingService service;

    @PostMapping
    @PreAuthorize("hasAuthority('booking:create')")
    public R<BookingDtos.View> create(@Valid @RequestBody BookingDtos.CreateRequest body) {
        return R.ok(service.create(tenant(), body));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('booking:view')")
    public R<java.util.List<BookingDtos.View>> list(
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "orderId", required = false) Long orderId) {
        return R.ok(service.list(tenant(), status, orderId));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('booking:view')")
    public R<BookingDtos.View> get(@PathVariable Long id) {
        return R.ok(service.get(tenant(), id));
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("hasAuthority('booking:submit')")
    public R<BookingDtos.View> submit(@PathVariable Long id) {
        return R.ok(service.submit(tenant(), id));
    }

    @PostMapping("/{id}/acknowledge")
    @PreAuthorize("hasAuthority('booking:acknowledge')")
    public R<BookingDtos.View> acknowledge(@PathVariable Long id,
                                           @RequestBody(required = false) Map<String, Object> body) {
        return R.ok(service.acknowledge(tenant(), id, str(body, "confirmNo")));
    }

    @PostMapping("/{id}/confirm")
    @PreAuthorize("hasAuthority('booking:confirm')")
    public R<BookingDtos.View> confirm(@PathVariable Long id) {
        return R.ok(service.confirm(tenant(), id));
    }

    @PostMapping("/{id}/allocate")
    @PreAuthorize("hasAuthority('booking:allocate')")
    public R<BookingDtos.View> allocate(@PathVariable Long id,
                                        @RequestBody(required = false) Map<String, Object> body) {
        return R.ok(service.allocate(tenant(), id, str(body, "allocatedSpace")));
    }

    @PostMapping("/{id}/return")
    @PreAuthorize("hasAuthority('booking:return')")
    public R<BookingDtos.View> returned(@PathVariable Long id,
                                        @RequestBody(required = false) Map<String, Object> body) {
        return R.ok(service.returned(tenant(), id, str(body, "reason")));
    }

    @PostMapping("/{id}/amend")
    @PreAuthorize("hasAuthority('booking:amend')")
    public R<BookingDtos.View> amend(@PathVariable Long id,
                                     @RequestBody(required = false) Map<String, Object> body) {
        return R.ok(service.amend(tenant(), id, str(body, "reason")));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('booking:cancel')")
    public R<BookingDtos.View> cancel(@PathVariable Long id,
                                      @RequestBody(required = false) Map<String, Object> body) {
        return R.ok(service.cancel(tenant(), id, str(body, "reason")));
    }

    private static Long tenant() {
        Long t = TenantContext.get();
        if (t == null) throw new BookingException(BookingErrorCode.PARAM_INVALID, "缺少租户上下文");
        return t;
    }

    private static String str(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) return null;
        return String.valueOf(body.get(key));
    }
}
