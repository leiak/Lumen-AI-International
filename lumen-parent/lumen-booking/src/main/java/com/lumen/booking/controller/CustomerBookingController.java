package com.lumen.booking.controller;

import com.lumen.booking.dto.BlDtos;
import com.lumen.booking.dto.BookingDtos;
import com.lumen.booking.dto.ContainerDtos;
import com.lumen.booking.dto.SiDtos;
import com.lumen.booking.service.BlService;
import com.lumen.booking.service.BookingService;
import com.lumen.booking.service.ContainerService;
import com.lumen.booking.service.SiService;
import com.lumen.common.api.R;
import com.lumen.customer.web.PortalIdentity;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 门户端订舱/单证只读接口（4.60）.
 *
 * <p>tenantId / customerId 只从 {@link PortalIdentity} 取，不读 body/query；
 * 单证三个列表端点先做订舱归属闸（{@link BookingService#getOwned}），再复用 4.59 的
 * {@code listByBooking}。门户端不提供订舱创建/状态动作；BL 确认/驳回由
 * {@link CustomerBlController} 提供。
 */
@RestController
@RequestMapping("/api/customer/bookings")
@RequiredArgsConstructor
public class CustomerBookingController {
    private final BookingService bookingService;
    private final BlService blService;
    private final SiService siService;
    private final ContainerService containerService;

    @GetMapping
    @PreAuthorize("hasAuthority('customer:booking:view')")
    public R<List<BookingDtos.View>> list(@RequestParam(name = "status", required = false) String status) {
        return R.ok(bookingService.listForCustomer(PortalIdentity.requireTenantId(),
                PortalIdentity.requireCounterpartyId(), status));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('customer:booking:view')")
    public R<BookingDtos.View> get(@PathVariable Long id) {
        return R.ok(bookingService.getOwned(PortalIdentity.requireTenantId(), id,
                PortalIdentity.requireCounterpartyId()));
    }

    @GetMapping("/{id}/bls")
    @PreAuthorize("hasAuthority('customer:bl:view')")
    public R<List<BlDtos.View>> listBls(@PathVariable Long id) {
        Long tenant = PortalIdentity.requireTenantId();
        bookingService.getOwned(tenant, id, PortalIdentity.requireCounterpartyId());
        return R.ok(blService.listByBooking(tenant, id));
    }

    @GetMapping("/{id}/sis")
    @PreAuthorize("hasAuthority('customer:si:view')")
    public R<List<SiDtos.View>> listSis(@PathVariable Long id) {
        Long tenant = PortalIdentity.requireTenantId();
        bookingService.getOwned(tenant, id, PortalIdentity.requireCounterpartyId());
        return R.ok(siService.listByBooking(tenant, id));
    }

    @GetMapping("/{id}/containers")
    @PreAuthorize("hasAuthority('customer:container:view')")
    public R<List<ContainerDtos.View>> listContainers(@PathVariable Long id) {
        Long tenant = PortalIdentity.requireTenantId();
        bookingService.getOwned(tenant, id, PortalIdentity.requireCounterpartyId());
        return R.ok(containerService.listByBooking(tenant, id));
    }
}
