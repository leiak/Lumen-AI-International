import { http } from './http';
import type { ApiResponse } from '../types/portal';

/**
 * 4.57 — 门户站内信消息中心与退订 service.
 *
 * Endpoints (http baseURL = "/api"):
 *   GET  /api/customer/notifications              当前用户 IN_APP 消息分页（pageNum/pageSize/unreadOnly）
 *   GET  /api/customer/notifications/unread-count 未读数 {count}
 *   POST /api/customer/notifications/{id}/read    单条已读（幂等）
 *   POST /api/customer/notifications/read-all     全部已读 {updated}
 *   POST /api/customer/notifications/unsubscribe  退订 {channel: EMAIL|SMS, reason?}
 */

const BASE = '/customer/notifications';

export interface PortalNotificationMessage {
  id: number;
  messageNo?: string;
  templateCode?: string;
  channel?: string;
  subject?: string | null;
  content?: string | null;
  status?: string;
  sentAt?: string | null;
  readAt?: string | null;
  createdAt?: string | null;
}

export interface PortalNotificationPage {
  records: PortalNotificationMessage[];
  total: number;
  pageNum: number;
  pageSize: number;
}

export interface UnreadCountView {
  count: number;
}

export interface ReadAllView {
  updated: number;
}

export interface PortalUnsubscribeView {
  id: number;
  channel: string;
  receiverAddr: string;
  reason?: string | null;
  createdAt?: string | null;
}

export const portalNotificationService = {
  async list(pageNum = 1, pageSize = 20, unreadOnly = false): Promise<PortalNotificationPage> {
    const r = await http.get<ApiResponse<PortalNotificationPage>>(BASE, {
      params: { pageNum, pageSize, unreadOnly },
    });
    return r.data.data;
  },

  async unreadCount(): Promise<UnreadCountView> {
    const r = await http.get<ApiResponse<UnreadCountView>>(`${BASE}/unread-count`);
    return r.data.data;
  },

  async markRead(id: number): Promise<PortalNotificationMessage> {
    const r = await http.post<ApiResponse<PortalNotificationMessage>>(`${BASE}/${id}/read`);
    return r.data.data;
  },

  async markAllRead(): Promise<ReadAllView> {
    const r = await http.post<ApiResponse<ReadAllView>>(`${BASE}/read-all`);
    return r.data.data;
  },

  async unsubscribe(channel: 'EMAIL' | 'SMS', reason?: string): Promise<PortalUnsubscribeView> {
    const body: { channel: 'EMAIL' | 'SMS'; reason?: string } = { channel };
    if (reason) body.reason = reason;
    const r = await http.post<ApiResponse<PortalUnsubscribeView>>(`${BASE}/unsubscribe`, body);
    return r.data.data;
  },
};
