package com.lumen.notification.controller;

import com.lumen.common.api.PageResult;
import com.lumen.common.api.R;
import com.lumen.common.audit.Audit;
import com.lumen.notification.dto.NotificationDtos;
import com.lumen.notification.service.NotificationMessageService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 通知消息记录管理端端点（4.57）. */
@RestController
@RequestMapping("/api/v1/notification/messages")
@RequiredArgsConstructor
public class NotificationMessageController {

    private final NotificationMessageService messageService;

    @GetMapping
    @PreAuthorize("hasAuthority('notification:message:list')")
    public R<PageResult<NotificationDtos.MessageVO>> page(
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "20") long pageSize,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String channel,
            @RequestParam(required = false) String templateCode,
            @RequestParam(required = false) String keyword) {
        return R.ok(messageService.page(pageNum, pageSize, status, channel, templateCode, keyword));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('notification:message:view')")
    public R<NotificationDtos.MessageVO> detail(@PathVariable Long id) {
        return R.ok(messageService.getDetail(id));
    }

    @PostMapping("/{id}/retry")
    @PreAuthorize("hasAuthority('notification:message:retry')")
    @Audit(action = "retry", resource = "notification-message")
    public R<NotificationDtos.MessageVO> retry(@PathVariable Long id) {
        return R.ok(messageService.retry(id));
    }
}
