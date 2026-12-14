package com.lumen.tracking.service;

import com.lumen.tracking.dto.TrackingDtos;
import com.lumen.tracking.entity.TrackingEvent;

/** 异常事件响应流转与 SLA. */
public interface ExceptionService {
    TrackingDtos.ExceptionView create(Long tenantId, TrackingDtos.ExceptionCreateRequest request);

    /** 由已发布的跟踪事件命中异常规则时创建，并回填事件 exception_event_id. */
    TrackingDtos.ExceptionView createFromEvent(Long tenantId, TrackingEvent event, String standardEventType);

    TrackingDtos.ExceptionView assign(Long tenantId, Long exceptionId, Long assignee);

    TrackingDtos.ExceptionView escalate(Long tenantId, Long exceptionId, String reason);

    TrackingDtos.ExceptionView ticket(Long tenantId, Long exceptionId, String ticketNo);

    TrackingDtos.ExceptionView resolve(Long tenantId, Long exceptionId, String solution);

    TrackingDtos.ExceptionView close(Long tenantId, Long exceptionId);

    TrackingDtos.ExceptionView reopen(Long tenantId, Long exceptionId, String reason);

    TrackingDtos.ExceptionView get(Long tenantId, Long exceptionId);

    /** 管理端异常列表（Iteration 4.23）：按状态与等级过滤，id 倒序；空白参数忽略. */
    java.util.List<TrackingDtos.ExceptionView> list(Long tenantId, String status, String severity);
}
