/**
 * services/segment/segment.ts — HTTP surface lock (Iteration 4.24, T2).
 *
 * 9 个管理端点。`GET /segments` 是本迭代 T1 补的列表接口（此前只有按委托单查）。
 * advance/cancel 的 body 与后端 DTO 对齐：AdvanceRequest(action, reason, requestId)；
 * cancel 收 Map，取 `reason`。
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';

vi.mock('@/services/request', () => {
  const get = vi.fn();
  const post = vi.fn();
  const request = { get, post, put: vi.fn(), delete: vi.fn() };
  return { request, default: request, ApiError: class extends Error {} };
});

import { request } from '@/services/request';
import { segmentService } from '@/services/segment/segment';

describe('segmentService', () => {
  beforeEach(() => vi.clearAllMocks());

  it('list() GETs /segments with status + orderId + mode', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([{ id: 1, segmentNoLabel: 'SEG-1' }]);

    const rows = await segmentService.list({ status: 'PICKED', orderId: 7, mode: 'SEA' });

    expect(request.get).toHaveBeenCalledWith('/segments', {
      params: { status: 'PICKED', orderId: 7, mode: 'SEA' },
    });
    expect(rows[0].segmentNoLabel).toBe('SEG-1');
  });

  it('list() drops blank filters', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([]);

    await segmentService.list({ status: '  ', mode: '', orderId: undefined });

    expect(request.get).toHaveBeenCalledWith('/segments', { params: {} });
  });

  it('export() GETs /segments/export as blob with filters + format', async () => {
    const blob = new Blob(['pdf'], { type: 'application/pdf' });
    vi.mocked(request.get).mockResolvedValueOnce(blob);

    const out = await segmentService.export('pdf', { status: 'IN_TRANSIT', orderId: 11, mode: 'OCEAN' });

    expect(request.get).toHaveBeenCalledWith('/segments/export', {
      params: { status: 'IN_TRANSIT', orderId: 11, mode: 'OCEAN', format: 'pdf' },
      responseType: 'blob',
    });
    expect(out).toBe(blob);
  });

  it('export() drops blank mode and keeps format', async () => {
    vi.mocked(request.get).mockResolvedValueOnce(new Blob([]));

    await segmentService.export('xlsx', { mode: '  ' });

    expect(request.get).toHaveBeenCalledWith('/segments/export', {
      params: { format: 'xlsx' },
      responseType: 'blob',
    });
  });

  it('get() GETs /segments/{id}', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ id: 3 });
    await segmentService.get(3);
    expect(request.get).toHaveBeenCalledWith('/segments/3');
  });

  it('create() POSTs /segments with body', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 9 });
    const body = { orderId: 7, segmentNo: 1, segmentMode: 'SEA' };
    await segmentService.create(body);
    expect(request.post).toHaveBeenCalledWith('/segments', body);
  });

  it('advance() POSTs the action payload to /{id}/advance', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3 });
    const body = { action: 'pick', reason: '提货', requestId: 'req-1' };

    await segmentService.advance(3, body);

    expect(request.post).toHaveBeenCalledWith('/segments/3/advance', body);
  });

  it('cancel() POSTs {reason} to /{id}/cancel', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3 });

    await segmentService.cancel(3, '客户取消');

    expect(request.post).toHaveBeenCalledWith('/segments/3/cancel', { reason: '客户取消' });
  });

  it('handover() POSTs /segments/handovers', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 2 });
    const body = { orderId: 7, fromSegmentId: 1, toSegmentId: 2, handoverType: 'TRANSFER' };
    await segmentService.handover(body);
    expect(request.post).toHaveBeenCalledWith('/segments/handovers', body);
  });

  it('handoversByOrder() / overall() / trace() use the read endpoints', async () => {
    vi.mocked(request.get).mockResolvedValue([]);

    await segmentService.handoversByOrder(7);
    await segmentService.overall(7);
    await segmentService.trace(2);

    expect(request.get).toHaveBeenNthCalledWith(1, '/segments/handovers/orders/7');
    expect(request.get).toHaveBeenNthCalledWith(2, '/segments/orders/7/overall');
    expect(request.get).toHaveBeenNthCalledWith(3, '/segments/handovers/2/trace');
  });
});
