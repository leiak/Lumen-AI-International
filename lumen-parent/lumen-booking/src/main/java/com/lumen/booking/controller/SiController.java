package com.lumen.booking.controller;

import com.lumen.booking.BookingErrorCode;
import com.lumen.booking.BookingException;
import com.lumen.booking.dto.SiDtos;
import com.lumen.booking.service.SiService;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 管理端补料接口. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class SiController {
    private final SiService service;

    @PostMapping("/bookings/{bookingId}/si")
    @PreAuthorize("hasAuthority('si:create')")
    public R<SiDtos.View> create(@PathVariable Long bookingId,
                                 @Valid @RequestBody SiDtos.CreateRequest body) {
        return R.ok(service.createDraft(tenant(), withBooking(bookingId, body)));
    }

    @GetMapping("/si/{id}")
    @PreAuthorize("hasAuthority('si:view')")
    public R<SiDtos.View> get(@PathVariable Long id) {
        return R.ok(service.get(tenant(), id));
    }

    /** 4.59：按订舱列补料（管理端详情页签）。 */
    @GetMapping("/bookings/{bookingId}/sis")
    @PreAuthorize("hasAuthority('si:view')")
    public R<java.util.List<SiDtos.View>> listByBooking(@PathVariable Long bookingId) {
        return R.ok(service.listByBooking(tenant(), bookingId));
    }

    @PostMapping("/si/{id}/submit")
    @PreAuthorize("hasAuthority('si:submit')")
    public R<SiDtos.View> submit(@PathVariable Long id) {
        return R.ok(service.submit(tenant(), id));
    }

    @PostMapping("/si/{id}/confirm")
    @PreAuthorize("hasAuthority('si:confirm')")
    public R<SiDtos.View> confirm(@PathVariable Long id) {
        return R.ok(service.confirm(tenant(), id));
    }

    @PostMapping("/si/{id}/reject")
    @PreAuthorize("hasAuthority('si:reject')")
    public R<SiDtos.View> reject(@PathVariable Long id,
                                 @RequestBody(required = false) Map<String, Object> body) {
        return R.ok(service.reject(tenant(), id, str(body, "reason")));
    }

    @PostMapping("/si/{id}/complete")
    @PreAuthorize("hasAuthority('si:complete')")
    public R<SiDtos.View> complete(@PathVariable Long id) {
        return R.ok(service.complete(tenant(), id));
    }

    private static SiDtos.CreateRequest withBooking(Long bookingId, SiDtos.CreateRequest body) {
        return new SiDtos.CreateRequest(bookingId, body.vgmWeightKg(), body.vgmMethod(),
                body.vgmCertNo(), body.amsNo(), body.ensNo(), body.afrNo(), body.isrNo(),
                body.isDangerous());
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
