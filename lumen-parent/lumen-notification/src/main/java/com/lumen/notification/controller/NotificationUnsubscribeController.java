package com.lumen.notification.controller;

import com.lumen.common.api.PageResult;
import com.lumen.common.api.R;
import com.lumen.common.audit.Audit;
import com.lumen.notification.dto.NotificationDtos;
import com.lumen.notification.service.NotificationInboxService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 通知退订管理端端点（4.57）. */
@RestController
@RequestMapping("/api/v1/notification/unsubscribes")
@RequiredArgsConstructor
public class NotificationUnsubscribeController {

    private final NotificationInboxService inboxService;

    @GetMapping
    @PreAuthorize("hasAuthority('notification:unsubscribe:list')")
    public R<PageResult<NotificationDtos.UnsubscribeVO>> page(
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "20") long pageSize,
            @RequestParam(required = false) String channel,
            @RequestParam(required = false) String keyword) {
        return R.ok(inboxService.pageUnsubscribes(pageNum, pageSize, channel, keyword));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('notification:unsubscribe:manage')")
    @Audit(action = "restore", resource = "notification-unsubscribe")
    public R<Void> restore(@PathVariable Long id) {
        inboxService.restoreUnsubscribe(id);
        return R.ok(null);
    }
}
