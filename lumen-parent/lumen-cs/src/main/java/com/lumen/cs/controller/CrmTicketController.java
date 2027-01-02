package com.lumen.cs.controller;

import com.lumen.common.api.PageResult;
import com.lumen.common.api.R;
import com.lumen.common.security.SecurityUtil;
import com.lumen.common.tenant.TenantContext;
import com.lumen.cs.dto.CrmTicketDtos;
import com.lumen.cs.service.CrmTicketService;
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

import java.util.List;

/**
 * CRM 服务工单管理端端点（Iteration 4.61）.
 *
 * <p>权限（V69）：list/view/create/assign/handle/close/escalate/rate。
 */
@RestController
@RequestMapping("/api/v1/cs/tickets")
@RequiredArgsConstructor
public class CrmTicketController {

    private final CrmTicketService service;

    @GetMapping
    @PreAuthorize("hasAuthority('cs:ticket:list')")
    public R<PageResult<CrmTicketDtos.View>> page(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "20") long size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String priority,
            @RequestParam(required = false) String ticketType,
            @RequestParam(required = false) Long assigneeId,
            @RequestParam(required = false) String keyword) {
        return R.ok(service.page(TenantContext.require(), null, status, priority, ticketType,
                assigneeId, keyword, current, size));
    }

    @GetMapping("/assignees")
    @PreAuthorize("hasAuthority('cs:ticket:view')")
    public R<List<CrmTicketDtos.AssigneeView>> assignees() {
        return R.ok(service.listAssignees(TenantContext.require()));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('cs:ticket:view')")
    public R<CrmTicketDtos.View> get(@PathVariable Long id) {
        return R.ok(service.get(TenantContext.require(), id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('cs:ticket:create')")
    public R<CrmTicketDtos.View> create(@Valid @RequestBody CrmTicketDtos.CreateRequest req) {
        return R.ok(service.create(TenantContext.require(), SecurityUtil.getCurrentUserId(), req));
    }

    @PostMapping("/{id}/assign")
    @PreAuthorize("hasAuthority('cs:ticket:assign')")
    public R<CrmTicketDtos.View> assign(@PathVariable Long id,
                                        @Valid @RequestBody CrmTicketDtos.AssignRequest req) {
        return R.ok(service.assign(TenantContext.require(), id, SecurityUtil.getCurrentUserId(), req));
    }

    @PostMapping("/{id}/start")
    @PreAuthorize("hasAuthority('cs:ticket:handle')")
    public R<CrmTicketDtos.View> start(@PathVariable Long id) {
        return R.ok(service.start(TenantContext.require(), id, SecurityUtil.getCurrentUserId()));
    }

    @PostMapping("/{id}/resolve")
    @PreAuthorize("hasAuthority('cs:ticket:handle')")
    public R<CrmTicketDtos.View> resolve(@PathVariable Long id,
                                         @Valid @RequestBody CrmTicketDtos.ResolveRequest req) {
        return R.ok(service.resolve(TenantContext.require(), id, SecurityUtil.getCurrentUserId(), req));
    }

    @PostMapping("/{id}/close")
    @PreAuthorize("hasAuthority('cs:ticket:close')")
    public R<CrmTicketDtos.View> close(@PathVariable Long id) {
        return R.ok(service.close(TenantContext.require(), id, SecurityUtil.getCurrentUserId()));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('cs:ticket:handle')")
    public R<CrmTicketDtos.View> cancel(@PathVariable Long id,
                                        @Valid @RequestBody CrmTicketDtos.CancelRequest req) {
        return R.ok(service.cancel(TenantContext.require(), id, SecurityUtil.getCurrentUserId(), req));
    }

    @PostMapping("/{id}/escalate")
    @PreAuthorize("hasAuthority('cs:ticket:escalate')")
    public R<CrmTicketDtos.View> escalate(@PathVariable Long id,
                                          @Valid @RequestBody CrmTicketDtos.EscalateRequest req) {
        return R.ok(service.escalate(TenantContext.require(), id, SecurityUtil.getCurrentUserId(), req));
    }

    @PostMapping("/{id}/rate")
    @PreAuthorize("hasAuthority('cs:ticket:rate')")
    public R<CrmTicketDtos.View> rate(@PathVariable Long id,
                                      @Valid @RequestBody CrmTicketDtos.RateRequest req) {
        return R.ok(service.rate(TenantContext.require(), id, SecurityUtil.getCurrentUserId(), req));
    }

    @PostMapping("/{id}/comment")
    @PreAuthorize("hasAuthority('cs:ticket:handle')")
    public R<CrmTicketDtos.View> comment(@PathVariable Long id,
                                         @Valid @RequestBody CrmTicketDtos.CommentRequest req) {
        return R.ok(service.comment(TenantContext.require(), id, SecurityUtil.getCurrentUserId(), req));
    }
}
