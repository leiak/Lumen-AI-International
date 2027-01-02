import { http } from './http';
import type { ApiResponse } from '../types/portal';

/**
 * 4.64 — 客户门户工单自助 service.
 *
 * Endpoints (http baseURL = "/api")：
 *   POST /api/customer/tickets               建工单（source/customerId 由后端强制，body 不收 orderId/exceptionId）
 *   GET  /api/customer/tickets               我的工单分页（强制按当前客户过滤）
 *   GET  /api/customer/tickets/{id}          详情（含处理流水 logs）
 *   POST /api/customer/tickets/{id}/rate     满意度评价（RESOLVED/CLOSED 且仅一次）
 *   POST /api/customer/tickets/{id}/comment  补充说明
 */

const BASE = '/customer/tickets';

export interface PortalTicketView {
  id: number;
  ticketNo: string;
  title: string;
  description?: string | null;
  ticketType?: string;
  source?: string;
  priority?: string;
  status?: string;
  customerId?: number | null;
  assigneeId?: number | null;
  assigneeName?: string | null;
  escalated?: boolean;
  escalationLevel?: number;
  resolution?: string | null;
  satisfactionRating?: number | null;
  satisfactionComment?: string | null;
  ratedAt?: string | null;
  resolvedAt?: string | null;
  closedAt?: string | null;
  cancelledAt?: string | null;
  cancelReason?: string | null;
  createdAt?: string | null;
  updatedAt?: string | null;
  logs?: PortalTicketLogView[];
}

export interface PortalTicketLogView {
  id: number;
  action?: string;
  fromStatus?: string | null;
  toStatus?: string | null;
  operatorName?: string | null;
  content?: string | null;
  createdAt?: string | null;
}

export interface PortalTicketPage {
  records: PortalTicketView[];
  total: number;
  pageNum: number;
  pageSize: number;
}

export interface PortalTicketCreateRequest {
  title: string;
  description?: string;
  ticketType?: string;
  priority?: string;
}

export const TICKET_TYPE_LABEL: Record<string, string> = {
  COMPLAINT: '投诉',
  INQUIRY: '咨询',
  CLAIM: '索赔',
  SUGGESTION: '建议',
  OTHER: '其它',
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

/** 流水动作 → 展示文案（对齐管理端 ticket.ts 的 TICKET_ACTION_LABEL 子集）。 */
export const TICKET_ACTION_LABEL: Record<string, string> = {
  CREATE: '创建工单',
  ASSIGN: '分派',
  START: '开始处理',
  RESOLVE: '解决',
  CLOSE: '关闭',
  CANCEL: '取消',
  ESCALATE: '升级',
  RATE: '满意度评价',
  COMMENT: '备注',
};

export const portalTicketService = {
  async create(req: PortalTicketCreateRequest): Promise<PortalTicketView> {
    const r = await http.post<ApiResponse<PortalTicketView>>(BASE, req);
    return r.data.data;
  },

  async list(
    current = 1,
    size = 20,
    filters?: { status?: string; priority?: string; ticketType?: string; keyword?: string },
  ): Promise<PortalTicketPage> {
    const params: Record<string, unknown> = { current, size };
    if (filters?.status) params.status = filters.status;
    if (filters?.priority) params.priority = filters.priority;
    if (filters?.ticketType) params.ticketType = filters.ticketType;
    if (filters?.keyword) params.keyword = filters.keyword;
    const r = await http.get<ApiResponse<PortalTicketPage>>(BASE, { params });
    return r.data.data;
  },

  async get(id: number): Promise<PortalTicketView> {
    const r = await http.get<ApiResponse<PortalTicketView>>(`${BASE}/${id}`);
    return r.data.data;
  },

  async rate(id: number, rating: number, comment?: string): Promise<PortalTicketView> {
    const body: { rating: number; comment?: string } = { rating };
    if (comment) body.comment = comment;
    const r = await http.post<ApiResponse<PortalTicketView>>(`${BASE}/${id}/rate`, body);
    return r.data.data;
  },

  async comment(id: number, content: string): Promise<PortalTicketView> {
    const r = await http.post<ApiResponse<PortalTicketView>>(`${BASE}/${id}/comment`, {
      content,
    });
    return r.data.data;
  },
};
