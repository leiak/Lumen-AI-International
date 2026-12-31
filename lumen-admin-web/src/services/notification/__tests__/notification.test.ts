/**
 * services/notification/notification.ts — smoke tests (Iteration 4.57).
 *
 * 锁通知消息中心/退订管理 5 端点 + 权限常量。
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';

vi.mock('@/services/request', () => {
  const get = vi.fn();
  const post = vi.fn();
  const put = vi.fn();
  const del = vi.fn();
  const request = { get, post, put, delete: del };
  return {
    request,
    default: request,
    PageResult: class {},
    R: class {},
    ApiError: class extends Error {},
  };
});

import { request } from '@/services/request';
import { notificationService, NOTIFICATION_PERMS } from '@/services/notification/notification';

describe('notificationService', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('exposes notification:* permission constants (5 keys)', () => {
    expect(NOTIFICATION_PERMS).toEqual({
      messageList: 'notification:message:list',
      messageView: 'notification:message:view',
      messageRetry: 'notification:message:retry',
      unsubscribeList: 'notification:unsubscribe:list',
      unsubscribeManage: 'notification:unsubscribe:manage',
    });
  });

  it('messagePage() GETs /notification/messages with filters', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({
      records: [],
      total: 0,
      pageNum: 1,
      pageSize: 20,
    });
    const params = {
      pageNum: 1,
      pageSize: 20,
      status: 'DEAD',
      channel: 'EMAIL',
      templateCode: 'ORDER_STATUS',
      keyword: 'a@b.com',
    };
    const res = await notificationService.messagePage(params);
    const [path, opts] = vi.mocked(request.get).mock.calls[0];
    expect(path).toBe('/notification/messages');
    expect(opts?.params).toEqual(params);
    expect(res.total).toBe(0);
  });

  it('messageDetail() GETs /notification/messages/{id}', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ id: 7, messageNo: 'NTF20261231-0001' });
    const res = await notificationService.messageDetail(7);
    expect(vi.mocked(request.get).mock.calls[0][0]).toBe('/notification/messages/7');
    expect(res.id).toBe(7);
  });

  it('retryMessage() POSTs /notification/messages/{id}/retry', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 7, status: 'SENT' });
    const res = await notificationService.retryMessage(7);
    expect(vi.mocked(request.post).mock.calls[0][0]).toBe('/notification/messages/7/retry');
    expect(res.status).toBe('SENT');
  });

  it('unsubscribePage() GETs /notification/unsubscribes with filters', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({
      records: [],
      total: 0,
      pageNum: 1,
      pageSize: 20,
    });
    const params = { pageNum: 1, pageSize: 20, channel: 'EMAIL', keyword: 'a@b.com' };
    await notificationService.unsubscribePage(params);
    const [path, opts] = vi.mocked(request.get).mock.calls[0];
    expect(path).toBe('/notification/unsubscribes');
    expect(opts?.params).toEqual(params);
  });

  it('restoreUnsubscribe() DELETEs /notification/unsubscribes/{id}', async () => {
    vi.mocked(request.delete).mockResolvedValueOnce(null);
    await notificationService.restoreUnsubscribe(9);
    expect(vi.mocked(request.delete).mock.calls[0][0]).toBe('/notification/unsubscribes/9');
  });
});
