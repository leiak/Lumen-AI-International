/**
 * services/tracking/tracking.ts — HTTP surface lock (Iteration 4.23, T2).
 *
 * 跟踪事件 3 个端点。`GET /tracking/events` 是本迭代新增的列表端点（T1 补口），
 * 此前只有 `GET /events/{id}` 与按委托单的时间线。
 *
 * 事件入站（`POST /events`）不在此 service —— 属承运人网关职责，管理端只读。
 */

import { describe, it, expect, vi } from 'vitest';

vi.mock('@/services/request', () => {
  const get = vi.fn();
  const post = vi.fn();
  const put = vi.fn();
  const del = vi.fn();
  const request = { get, post, put, delete: del };
  return { request, default: request, ApiError: class extends Error {} };
});

import { request } from '@/services/request';
import { trackingService } from '@/services/tracking/tracking';

describe('trackingService', () => {
  it('listEvents() GETs /tracking/events with orderId + pipelineStatus', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([{ id: 1, eventNo: 'TRK-1' }]);

    const rows = await trackingService.listEvents({ orderId: 7, pipelineStatus: 'PUBLISHED' });

    expect(request.get).toHaveBeenCalledWith('/tracking/events', {
      params: { orderId: 7, pipelineStatus: 'PUBLISHED' },
    });
    expect(rows[0].eventNo).toBe('TRK-1');
  });

  it('listEvents() drops blank status and undefined orderId', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([]);

    await trackingService.listEvents({ pipelineStatus: '  ' });

    expect(request.get).toHaveBeenCalledWith('/tracking/events', { params: {} });
  });

  it('exportEvents() GETs /tracking/events/export as blob with filters + format', async () => {
    const blob = new Blob(['pdf'], { type: 'application/pdf' });
    vi.mocked(request.get).mockResolvedValueOnce(blob);

    const out = await trackingService.exportEvents('pdf', { orderId: 11, pipelineStatus: 'PUBLISHED' });

    expect(request.get).toHaveBeenCalledWith('/tracking/events/export', {
      params: { orderId: 11, pipelineStatus: 'PUBLISHED', format: 'pdf' },
      responseType: 'blob',
    });
    expect(out).toBe(blob);
  });

  it('exportEvents() drops blank filter and keeps format', async () => {
    vi.mocked(request.get).mockResolvedValueOnce(new Blob([]));

    await trackingService.exportEvents('xlsx', { pipelineStatus: '  ' });

    expect(request.get).toHaveBeenCalledWith('/tracking/events/export', {
      params: { format: 'xlsx' },
      responseType: 'blob',
    });
  });

  it('getEvent() GETs /tracking/events/{id}', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ id: 3 });

    await trackingService.getEvent(3);

    expect(request.get).toHaveBeenCalledWith('/tracking/events/3');
  });

  it('timeline() GETs /tracking/orders/{orderId}/timeline', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([]);

    await trackingService.timeline(11);

    expect(request.get).toHaveBeenCalledWith('/tracking/orders/11/timeline');
  });
});
