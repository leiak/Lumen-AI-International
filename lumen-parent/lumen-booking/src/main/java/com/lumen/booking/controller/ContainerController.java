package com.lumen.booking.controller;

import com.lumen.booking.BookingErrorCode;
import com.lumen.booking.BookingException;
import com.lumen.booking.dto.ContainerDtos;
import com.lumen.booking.service.ContainerService;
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

/** 管理端集装箱节点接口. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ContainerController {
    private final ContainerService service;

    @PostMapping("/bookings/{bookingId}/containers")
    @PreAuthorize("hasAuthority('container:create')")
    public R<ContainerDtos.View> create(@PathVariable Long bookingId,
                                        @Valid @RequestBody ContainerDtos.CreateRequest body) {
        return R.ok(service.create(tenant(), withBooking(bookingId, body)));
    }

    @GetMapping("/containers/{id}")
    @PreAuthorize("hasAuthority('container:view')")
    public R<ContainerDtos.View> get(@PathVariable Long id) {
        return R.ok(service.get(tenant(), id));
    }

    /** 4.59：按订舱列集装箱（管理端详情页签）。 */
    @GetMapping("/bookings/{bookingId}/containers")
    @PreAuthorize("hasAuthority('container:view')")
    public R<java.util.List<ContainerDtos.View>> listByBooking(@PathVariable Long bookingId) {
        return R.ok(service.listByBooking(tenant(), bookingId));
    }

    @PostMapping("/containers/{id}/transition")
    @PreAuthorize("hasAuthority('container:transition')")
    public R<ContainerDtos.View> transition(@PathVariable Long id,
                                            @RequestBody Map<String, Object> body) {
        return R.ok(service.transition(tenant(), id, str(body, "action"), str(body, "reason")));
    }

    private static ContainerDtos.CreateRequest withBooking(Long bookingId,
                                                            ContainerDtos.CreateRequest body) {
        return new ContainerDtos.CreateRequest(bookingId, body.containerNo(), body.blId(),
                body.containerTypeCode(), body.sealNo(), body.carrierId(), body.vesselName(),
                body.voyageNo(), body.etd(), body.eta());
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
