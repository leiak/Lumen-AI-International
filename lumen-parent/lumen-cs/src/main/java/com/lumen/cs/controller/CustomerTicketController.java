package com.lumen.cs.controller;

import com.lumen.common.api.PageResult;
import com.lumen.common.api.R;
import com.lumen.cs.dto.CrmTicketDtos;
import com.lumen.cs.exception.CsErrorCode;
import com.lumen.cs.exception.CsException;
import com.lumen.cs.service.CrmTicketService;
import com.lumen.customer.web.PortalIdentity;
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

/**
 * 客户门户工单自助端点（Iteration 4.64，权限 V71 358–361）.
 *
 * <p>身份一律取自 {@link PortalIdentity}（JWT），body/query 里的 customerId 一律忽略。
 * 客户是"只进不改"的自助面：建单/查进度/评价/补充说明；分派/解决/关闭/取消/升级走管理端（4.61）。
 * 跨客户访问一律 403 {@code TICKET_CUSTOMER_MISMATCH(403001)}。
 */
@RestController
@RequestMapping("/api/customer/tickets")
@RequiredArgsConstructor
public class CustomerTicketController {

    private static final String PORTAL_SOURCE = "PORTAL";

    private final CrmTicketService service;

    @PostMapping
    @PreAuthorize("hasAuthority('customer:ticket:create')")
    public R<CrmTicketDtos.View> create(@Valid @RequestBody CrmTicketDtos.CreateRequest req) {
        Long tenantId = PortalIdentity.requireTenantId();
        Long customerId = PortalIdentity.requireCounterpartyId();
        // 强制 PORTAL 来源 + 门户客户归属；不收 orderId/exceptionId（关联由客服在管理端补充）
        CrmTicketDtos.CreateRequest scoped = new CrmTicketDtos.CreateRequest(
                req.title(), req.description(), req.ticketType(), PORTAL_SOURCE, req.priority(),
                customerId, null, null);
        return R.ok(service.create(tenantId, PortalIdentity.requireUserId(), scoped));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('customer:ticket:view')")
    public R<PageResult<CrmTicketDtos.View>> page(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "20") long size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String priority,
            @RequestParam(required = false) String ticketType,
            @RequestParam(required = false) String keyword) {
        Long tenantId = PortalIdentity.requireTenantId();
        Long customerId = PortalIdentity.requireCounterpartyId();
        return R.ok(service.page(tenantId, customerId, status, priority, ticketType,
                null, keyword, current, size));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('customer:ticket:view')")
    public R<CrmTicketDtos.View> get(@PathVariable Long id) {
        return R.ok(requireOwned(id));
    }

    @PostMapping("/{id}/rate")
    @PreAuthorize("hasAuthority('customer:ticket:rate')")
    public R<CrmTicketDtos.View> rate(@PathVariable Long id,
                                      @Valid @RequestBody CrmTicketDtos.RateRequest req) {
        Long tenantId = PortalIdentity.requireTenantId();
        Long userId = PortalIdentity.requireUserId();
        requireOwned(id);
        return R.ok(service.rate(tenantId, id, userId, req));
    }

    @PostMapping("/{id}/comment")
    @PreAuthorize("hasAuthority('customer:ticket:comment')")
    public R<CrmTicketDtos.View> comment(@PathVariable Long id,
                                         @Valid @RequestBody CrmTicketDtos.CommentRequest req) {
        Long tenantId = PortalIdentity.requireTenantId();
        Long userId = PortalIdentity.requireUserId();
        requireOwned(id);
        return R.ok(service.comment(tenantId, id, userId, req));
    }

    /** 归属守卫：工单不存在 404，不属于当前门户客户 403 {@code TICKET_CUSTOMER_MISMATCH}。 */
    private CrmTicketDtos.View requireOwned(Long ticketId) {
        Long tenantId = PortalIdentity.requireTenantId();
        Long customerId = PortalIdentity.requireCounterpartyId();
        CrmTicketDtos.View view = service.get(tenantId, ticketId);
        if (view.customerId() == null || !view.customerId().equals(customerId)) {
            throw new CsException(CsErrorCode.TICKET_CUSTOMER_MISMATCH,
                    "工单不属于当前客户");
        }
        return view;
    }
}
