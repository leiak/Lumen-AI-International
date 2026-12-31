/**
 * 4.57 — portalNotificationService 单测：5 端点 URL/方法/参数/解包。
 */

import { describe, it, expect, vi, beforeEach } from 'vitest';
import { http } from '../http';
import { portalNotificationService } from '../portalNotificationService';

vi.mock('../http');

function lastGet() {
  const calls = vi.mocked(http.get).mock.calls;
  return calls[calls.length - 1];
}

function lastPost() {
  const calls = vi.mocked(http.post).mock.calls;
  return calls[calls.length - 1];
}

describe('portalNotificationService', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('list 把 pageNum/pageSize/unreadOnly 送到 wire 并解包 data', async () => {
    const page = { records: [], total: 0, pageNum: 2, pageSize: 20 };
    vi.mocked(http.get).mockResolvedValueOnce({ data: { code: 0, data: page } });

    const r = await portalNotificationService.list(2, 20, true);

    expect(r).toEqual(page);
    const [url, cfg] = lastGet();
    expect(url).toBe('/customer/notifications');
    expect(cfg?.params).toEqual({ pageNum: 2, pageSize: 20, unreadOnly: true });
  });

  it('unreadCount GET /customer/notifications/unread-count', async () => {
    vi.mocked(http.get).mockResolvedValueOnce({ data: { code: 0, data: { count: 3 } } });

    const r = await portalNotificationService.unreadCount();

    expect(r).toEqual({ count: 3 });
    expect(lastGet()[0]).toBe('/customer/notifications/unread-count');
  });

  it('markRead POST /customer/notifications/{id}/read', async () => {
    const msg = { id: 5, readAt: '2026-12-31 10:00:00' };
    vi.mocked(http.post).mockResolvedValueOnce({ data: { code: 0, data: msg } });

    const r = await portalNotificationService.markRead(5);

    expect(r).toEqual(msg);
    expect(lastPost()[0]).toBe('/customer/notifications/5/read');
  });

  it('markAllRead POST /customer/notifications/read-all', async () => {
    vi.mocked(http.post).mockResolvedValueOnce({ data: { code: 0, data: { updated: 2 } } });

    const r = await portalNotificationService.markAllRead();

    expect(r).toEqual({ updated: 2 });
    expect(lastPost()[0]).toBe('/customer/notifications/read-all');
  });

  it('unsubscribe POST body {channel, reason?}', async () => {
    const unsub = { id: 1, channel: 'EMAIL', receiverAddr: 'a@b.com' };
    vi.mocked(http.post).mockResolvedValueOnce({ data: { code: 0, data: unsub } });

    const r = await portalNotificationService.unsubscribe('EMAIL', '不想收');

    expect(r).toEqual(unsub);
    const [url, body] = lastPost();
    expect(url).toBe('/customer/notifications/unsubscribe');
    expect(body).toEqual({ channel: 'EMAIL', reason: '不想收' });
  });
});
