/**
 * Notification message center service (Iteration 4.57).
 *
 * Wraps the backend admin endpoints:
 *   GET    /notification/messages              消息记录分页（status/channel/templateCode/keyword）
 *   GET    /notification/messages/{id}         消息详情
 *   POST   /notification/messages/{id}/retry   手工重试（仅 RETRYING/DEAD）
 *   GET    /notification/unsubscribes          退订记录分页（channel/keyword）
 *   DELETE /notification/unsubscribes/{id}     恢复订阅（物理删）
 */

import { request } from '@/services/request';
import type { ApiEnvelope, PageResult } from '@/services/request';

/** Local alias for backend `R<T>` envelope. */
type R<T> = ApiEnvelope<T>;

async function asData<T>(p: Promise<unknown>): Promise<T> {
  return (await p) as T;
}

/** Backend permission codes (V67 seeds 336–340). */
export const NOTIFICATION_PERMS = {
  messageList: 'notification:message:list',
  messageView: 'notification:message:view',
  messageRetry: 'notification:message:retry',
  unsubscribeList: 'notification:unsubscribe:list',
  unsubscribeManage: 'notification:unsubscribe:manage',
} as const;

export type NotificationMessageStatus =
  | 'PENDING'
  | 'SENDING'
  | 'SENT'
  | 'RETRYING'
  | 'DEAD'
  | 'SKIPPED';

export interface NotificationMessage {
  id: number;
  messageNo: string;
  templateCode: string;
  channel: string;
  locale?: string;
  receiverUserId?: number | null;
  receiverCustomerId?: number | null;
  receiverAddr: string;
  bizType?: string | null;
  bizId?: number | null;
  eventKey?: string | null;
  subject?: string | null;
  content?: string | null;
  payloadJson?: string | null;
  dedupKey?: string | null;
  status: string;
  retryCount?: number;
  maxRetry?: number;
  nextRetryAt?: string | null;
  lastError?: string | null;
  sentAt?: string | null;
  readAt?: string | null;
  createdAt?: string;
}

export interface ListNotificationMessagesParams {
  pageNum?: number;
  pageSize?: number;
  status?: string;
  channel?: string;
  templateCode?: string;
  keyword?: string;
}

export interface NotificationUnsubscribe {
  id: number;
  channel: string;
  receiverAddr: string;
  reason?: string | null;
  createdAt?: string;
}

export interface ListNotificationUnsubscribesParams {
  pageNum?: number;
  pageSize?: number;
  channel?: string;
  keyword?: string;
}

export const notificationService = {
  /** GET /notification/messages — paged message records. */
  messagePage: (params: ListNotificationMessagesParams = {}) =>
    asData<PageResult<NotificationMessage>>(
      request.get<R<PageResult<NotificationMessage>>>('/notification/messages', { params }),
    ),

  /** GET /notification/messages/{id} — message detail. */
  messageDetail: (id: number) =>
    asData<NotificationMessage>(
      request.get<R<NotificationMessage>>(`/notification/messages/${id}`),
    ),

  /** POST /notification/messages/{id}/retry — manual retry (RETRYING/DEAD only). */
  retryMessage: (id: number) =>
    asData<NotificationMessage>(
      request.post<R<NotificationMessage>>(`/notification/messages/${id}/retry`, {}),
    ),

  /** GET /notification/unsubscribes — paged unsubscribe records. */
  unsubscribePage: (params: ListNotificationUnsubscribesParams = {}) =>
    asData<PageResult<NotificationUnsubscribe>>(
      request.get<R<PageResult<NotificationUnsubscribe>>>('/notification/unsubscribes', { params }),
    ),

  /** DELETE /notification/unsubscribes/{id} — restore subscription. */
  restoreUnsubscribe: (id: number) =>
    asData<void>(request.delete<R<void>>(`/notification/unsubscribes/${id}`)),
};
