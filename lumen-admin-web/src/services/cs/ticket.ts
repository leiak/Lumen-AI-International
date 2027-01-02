/**
 * Lumen Admin — CRM 服务工单 service（Iteration 4.61）.
 *
 * 后端：`lumen-cs` 的 `CrmTicketController`（`/api/v1/cs/tickets`）。
 * 权限（V69）：`cs:ticket:list/view/create/assign/handle/close/escalate/rate`。
 * 状态机 `CRM_TICKET`：NEW → ASSIGNED → IN_PROGRESS → RESOLVED → CLOSED；
 * NEW/ASSIGNED/IN_PROGRESS → CANCELLED。升级不改状态（层级 0–3），满意度回访仅一次（1–5）。
 */

import { request } from '@/services/request';
import type { ApiEnvelope, PageResult } from '@/services/request';

/** Local alias for backend `R<T>` envelope. */
type R<T> = ApiEnvelope<T>;

async function asData<T>(p: Promise<unknown>): Promise<T> {
  return (await p) as T;
}

/** Backend permission codes (V69 seeds 344–351). */
export const TICKET_PERMS = {
  list: 'cs:ticket:list',
  view: 'cs:ticket:view',
  create: 'cs:ticket:create',
  assign: 'cs:ticket:assign',
  handle: 'cs:ticket:handle',
  close: 'cs:ticket:close',
  escalate: 'cs:ticket:escalate',
  rate: 'cs:ticket:rate',
} as const;

export const TICKET_TYPE_LABEL: Record<string, string> = {
  COMPLAINT: '投诉',
  INQUIRY: '咨询',
  CLAIM: '索赔',
  SUGGESTION: '建议',
  OTHER: '其他',
};

export const TICKET_SOURCE_LABEL: Record<string, string> = {
  PHONE: '电话',
  EMAIL: '邮件',
  PORTAL: '门户',
  WECHAT: '微信',
  OTHER: '其他',
};

export const TICKET_PRIORITY_LABEL: Record<string, string> = {
  LOW: '低',
  NORMAL: '普通',
  HIGH: '高',
  URGENT: '紧急',
};

export const TICKET_STATUS_LABEL: Record<string, string> = {
  NEW: '新建',
  ASSIGNED: '已分派',
  IN_PROGRESS: '处理中',
  RESOLVED: '已解决',
  CLOSED: '已关闭',
  CANCELLED: '已取消',
};

export const TICKET_STATUS_COLOR: Record<string, string> = {
  NEW: 'default',
  ASSIGNED: 'blue',
  IN_PROGRESS: 'processing',
  RESOLVED: 'success',
  CLOSED: 'default',
  CANCELLED: 'default',
};

export const TICKET_ACTION_LABEL: Record<string, string> = {
  CREATE: '创建',
  ASSIGN: '分派',
  START: '开始处理',
  RESOLVE: '解决',
  CLOSE: '关闭',
  CANCEL: '取消',
  ESCALATE: '升级',
  RATE: '满意度回访',
  COMMENT: '跟进备注',
};

export interface CrmTicketLogView {
  id: number;
  action: string;
  fromStatus?: string | null;
  toStatus?: string | null;
  operatorId?: number | null;
  operatorName?: string | null;
  content?: string | null;
  createdAt?: string | null;
}

export interface CrmTicketView {
  id: number;
  ticketNo: string;
  title: string;
  description?: string | null;
  ticketType: string;
  source: string;
  priority: string;
  status: string;
  customerId?: number | null;
  orderId?: number | null;
  exceptionId?: number | null;
  assigneeId?: number | null;
  assigneeName?: string | null;
  escalated?: boolean;
  escalationLevel?: number;
  resolution?: string | null;
  satisfactionRating?: number | null;
  satisfactionComment?: string | null;
  ratedAt?: string | null;
  assignedAt?: string | null;
  startedAt?: string | null;
  resolvedAt?: string | null;
  closedAt?: string | null;
  cancelledAt?: string | null;
  cancelReason?: string | null;
  createdBy?: number | null;
  createdByName?: string | null;
  slaResponseDeadline?: string | null;
  slaResolveDeadline?: string | null;
  slaResponseBreached?: boolean;
  slaResolveBreached?: boolean;
  createdAt?: string | null;
  updatedAt?: string | null;
  logs?: CrmTicketLogView[];
}

export interface CrmTicketAssignee {
  id: number;
  username: string;
  displayName: string;
}

export interface ListTicketsParams {
  current?: number;
  pageNum?: number;
  size?: number;
  pageSize?: number;
  status?: string;
  priority?: string;
  ticketType?: string;
  assigneeId?: number;
  keyword?: string;
}

export interface CreateTicketPayload {
  title: string;
  description?: string;
  ticketType?: string;
  source?: string;
  priority?: string;
  customerId?: number;
  orderId?: number;
  exceptionId?: number;
}

export const ticketService = {
  /** GET /cs/tickets — 分页列表（current/size 规范参数）. */
  page: (params: ListTicketsParams = {}) => {
    const wire = {
      current: params.current ?? params.pageNum,
      size: params.size ?? params.pageSize,
      status: params.status,
      priority: params.priority,
      ticketType: params.ticketType,
      assigneeId: params.assigneeId,
      keyword: params.keyword,
    };
    return asData<PageResult<CrmTicketView>>(
      request.get<R<PageResult<CrmTicketView>>>('/cs/tickets', { params: wire }),
    );
  },

  /** GET /cs/tickets/{id} — 详情（含处理流水）. */
  detail: (id: number) =>
    asData<CrmTicketView>(request.get<R<CrmTicketView>>(`/cs/tickets/${id}`)),

  /** GET /cs/tickets/assignees — 可分派用户下拉. */
  assignees: () =>
    asData<CrmTicketAssignee[]>(request.get<R<CrmTicketAssignee[]>>('/cs/tickets/assignees')),

  /** POST /cs/tickets — 新建工单. */
  create: (payload: CreateTicketPayload) =>
    asData<CrmTicketView>(request.post<R<CrmTicketView>>('/cs/tickets', payload)),

  /** POST /cs/tickets/{id}/assign — 分派 / 改派. */
  assign: (id: number, assigneeId: number) =>
    asData<CrmTicketView>(
      request.post<R<CrmTicketView>>(`/cs/tickets/${id}/assign`, { assigneeId }),
    ),

  /** POST /cs/tickets/{id}/start — 开始处理. */
  start: (id: number) =>
    asData<CrmTicketView>(request.post<R<CrmTicketView>>(`/cs/tickets/${id}/start`, {})),

  /** POST /cs/tickets/{id}/resolve — 解决. */
  resolve: (id: number, resolution: string) =>
    asData<CrmTicketView>(
      request.post<R<CrmTicketView>>(`/cs/tickets/${id}/resolve`, { resolution }),
    ),

  /** POST /cs/tickets/{id}/close — 关闭. */
  close: (id: number) =>
    asData<CrmTicketView>(request.post<R<CrmTicketView>>(`/cs/tickets/${id}/close`, {})),

  /** POST /cs/tickets/{id}/cancel — 取消. */
  cancel: (id: number, reason: string) =>
    asData<CrmTicketView>(
      request.post<R<CrmTicketView>>(`/cs/tickets/${id}/cancel`, { reason }),
    ),

  /** POST /cs/tickets/{id}/escalate — 升级. */
  escalate: (id: number, reason: string) =>
    asData<CrmTicketView>(
      request.post<R<CrmTicketView>>(`/cs/tickets/${id}/escalate`, { reason }),
    ),

  /** POST /cs/tickets/{id}/rate — 满意度回访. */
  rate: (id: number, rating: number, comment?: string) =>
    asData<CrmTicketView>(
      request.post<R<CrmTicketView>>(`/cs/tickets/${id}/rate`, {
        rating,
        ...(comment !== undefined ? { comment } : {}),
      }),
    ),

  /** POST /cs/tickets/{id}/comment — 追加跟进备注. */
  comment: (id: number, content: string) =>
    asData<CrmTicketView>(
      request.post<R<CrmTicketView>>(`/cs/tickets/${id}/comment`, { content }),
    ),
};
