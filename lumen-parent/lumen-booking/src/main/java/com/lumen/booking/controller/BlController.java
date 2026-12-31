package com.lumen.booking.controller;

import com.lumen.booking.BookingErrorCode;
import com.lumen.booking.BookingException;
import com.lumen.booking.dto.BlDtos;
import com.lumen.booking.service.BlService;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

/** 管理端提单接口. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class BlController {
    private final BlService service;

    @PostMapping("/bookings/{bookingId}/bl")
    @PreAuthorize("hasAuthority('bl:create')")
    public R<BlDtos.View> create(@PathVariable Long bookingId,
                                 @Valid @RequestBody BlDtos.CreateRequest body) {
        return R.ok(service.createDraft(tenant(), withBooking(bookingId, body)));
    }

    @GetMapping("/bl/{id}")
    @PreAuthorize("hasAuthority('bl:view')")
    public R<BlDtos.View> get(@PathVariable Long id) {
        return R.ok(service.get(tenant(), id));
    }

    /** 4.59：按订舱列提单（管理端详情页签）。 */
    @GetMapping("/bookings/{bookingId}/bls")
    @PreAuthorize("hasAuthority('bl:view')")
    public R<java.util.List<BlDtos.View>> listByBooking(@PathVariable Long bookingId) {
        return R.ok(service.listByBooking(tenant(), bookingId));
    }

    @PostMapping("/bl/{id}/submit")
    @PreAuthorize("hasAuthority('bl:submit')")
    public R<BlDtos.View> submit(@PathVariable Long id) {
        return R.ok(service.submit(tenant(), id));
    }

    @PostMapping("/bl/{id}/confirm")
    @PreAuthorize("hasAuthority('bl:confirm')")
    public R<BlDtos.View> confirm(@PathVariable Long id) {
        return R.ok(service.confirm(tenant(), id));
    }

    @PostMapping("/bl/{id}/return")
    @PreAuthorize("hasAuthority('bl:return')")
    public R<BlDtos.View> returnDraft(@PathVariable Long id,
                                      @RequestBody(required = false) Map<String, Object> body) {
        return R.ok(service.returnToDraft(tenant(), id, str(body, "reason")));
    }

    @PostMapping("/bl/{id}/amend")
    @PreAuthorize("hasAuthority('bl:amend')")
    public R<BlDtos.View> amend(@PathVariable Long id,
                                @RequestBody(required = false) Map<String, Object> body) {
        BigDecimal fee = body == null || body.get("fee") == null
                ? BigDecimal.ZERO : new BigDecimal(String.valueOf(body.get("fee")));
        return R.ok(service.amend(tenant(), id, str(body, "reason"), fee));
    }

    @PostMapping("/bl/{id}/issue")
    @PreAuthorize("hasAuthority('bl:issue')")
    public R<BlDtos.View> issue(@PathVariable Long id,
                                @RequestBody(required = false) Map<String, Object> body) {
        LocalDate date = body == null || body.get("issueDate") == null
                ? null : LocalDate.parse(String.valueOf(body.get("issueDate")));
        return R.ok(service.issue(tenant(), id, date));
    }

    @PostMapping("/bl/{id}/release")
    @PreAuthorize("hasAuthority('bl:release')")
    public R<BlDtos.View> release(@PathVariable Long id,
                                  @RequestBody(required = false) Map<String, Object> body) {
        return R.ok(service.release(tenant(), id, str(body, "releasedTo")));
    }

    @PostMapping("/bl/{id}/telex-release")
    @PreAuthorize("hasAuthority('bl:telex-release')")
    public R<BlDtos.View> telexRelease(@PathVariable Long id,
                                       @RequestBody(required = false) Map<String, Object> body) {
        Object by = body == null ? null : body.get("authorizedBy");
        return R.ok(service.telexRelease(tenant(), id, by == null ? null : Long.valueOf(String.valueOf(by))));
    }

    @PostMapping("/bl/{id}/void")
    @PreAuthorize("hasAuthority('bl:void')")
    public R<BlDtos.View> voidBl(@PathVariable Long id,
                                 @RequestBody(required = false) Map<String, Object> body) {
        return R.ok(service.voidBl(tenant(), id, str(body, "reason")));
    }

    @PostMapping("/bl/{id}/render")
    @PreAuthorize("hasAuthority('bl:view')")
    public R<byte[]> render(@PathVariable Long id) {
        return R.ok(service.render(tenant(), "BL", id));
    }

    private static BlDtos.CreateRequest withBooking(Long bookingId, BlDtos.CreateRequest body) {
        return new BlDtos.CreateRequest(bookingId, body.blType(), body.shipperId(), body.consigneeId(),
                body.notifyPartyId(), body.releaseType(), body.freightTerm(), body.originalCopies(),
                body.marksAndNos(), body.cargoDesc(), body.totalPkgs(), body.totalWeight(),
                body.totalVolume(), body.cargo());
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
