package com.lumen.customer.controller;

import com.lumen.common.api.PageResult;
import com.lumen.common.api.R;
import com.lumen.customer.web.PortalIdentity;
import com.lumen.notification.dto.NotificationDtos;
import com.lumen.notification.service.NotificationInboxService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 客户门户 — 站内信消息中心与退订（4.57）. */
@RestController
@RequestMapping("/api/customer/notifications")
@RequiredArgsConstructor
public class PortalNotificationController {

    private final NotificationInboxService inboxService;

    @GetMapping
    public R<PageResult<NotificationDtos.MessageVO>> list(
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "20") long pageSize,
            @RequestParam(required = false) Boolean unreadOnly) {
        return R.ok(inboxService.inbox(
                PortalIdentity.requireTenantId(),
                PortalIdentity.requireUserId(),
                pageNum, pageSize, Boolean.TRUE.equals(unreadOnly)));
    }

    @GetMapping("/unread-count")
    public R<NotificationDtos.UnreadCountVO> unreadCount() {
        long count = inboxService.unreadCount(
                PortalIdentity.requireTenantId(), PortalIdentity.requireUserId());
        return R.ok(new NotificationDtos.UnreadCountVO(count));
    }

    @PostMapping("/{id}/read")
    public R<NotificationDtos.MessageVO> markRead(@PathVariable Long id) {
        return R.ok(inboxService.markRead(
                PortalIdentity.requireTenantId(), PortalIdentity.requireUserId(), id));
    }

    @PostMapping("/read-all")
    public R<NotificationDtos.ReadAllVO> markAllRead() {
        int updated = inboxService.markAllRead(
                PortalIdentity.requireTenantId(), PortalIdentity.requireUserId());
        return R.ok(new NotificationDtos.ReadAllVO(updated));
    }

    @PostMapping("/unsubscribe")
    public R<NotificationDtos.UnsubscribeVO> unsubscribe(
            @Valid @RequestBody NotificationDtos.UnsubscribeRequest request) {
        return R.ok(inboxService.unsubscribe(
                PortalIdentity.requireTenantId(), PortalIdentity.requireUserId(),
                request.getChannel(), request.getReason()));
    }
}
