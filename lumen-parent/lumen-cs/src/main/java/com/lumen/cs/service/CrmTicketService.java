package com.lumen.cs.service;

import com.lumen.common.api.PageResult;
import com.lumen.cs.dto.CrmTicketDtos;

import java.util.List;

/** CRM 服务工单服务（Iteration 4.61）：工单 + 分派 + 升级 + 满意度最小闭环. */
public interface CrmTicketService {

    CrmTicketDtos.View create(Long tenantId, Long operatorId, CrmTicketDtos.CreateRequest req);

    /**
     * 分页查询。
     *
     * @param customerId 客户范围过滤（null=不过滤，管理端传 null；门户端强制传 counterpartyId，4.64）
     */
    PageResult<CrmTicketDtos.View> page(Long tenantId, Long customerId, String status, String priority,
                                       String ticketType, Long assigneeId, String keyword,
                                       long current, long size);

    CrmTicketDtos.View get(Long tenantId, Long ticketId);

    CrmTicketDtos.View assign(Long tenantId, Long ticketId, Long operatorId, CrmTicketDtos.AssignRequest req);

    CrmTicketDtos.View start(Long tenantId, Long ticketId, Long operatorId);

    CrmTicketDtos.View resolve(Long tenantId, Long ticketId, Long operatorId, CrmTicketDtos.ResolveRequest req);

    CrmTicketDtos.View close(Long tenantId, Long ticketId, Long operatorId);

    CrmTicketDtos.View cancel(Long tenantId, Long ticketId, Long operatorId, CrmTicketDtos.CancelRequest req);

    CrmTicketDtos.View escalate(Long tenantId, Long ticketId, Long operatorId, CrmTicketDtos.EscalateRequest req);

    CrmTicketDtos.View rate(Long tenantId, Long ticketId, Long operatorId, CrmTicketDtos.RateRequest req);

    CrmTicketDtos.View comment(Long tenantId, Long ticketId, Long operatorId, CrmTicketDtos.CommentRequest req);

    List<CrmTicketDtos.AssigneeView> listAssignees(Long tenantId);
}
