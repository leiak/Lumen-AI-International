/**
 * services/booking/booking.ts — HTTP surface lock (Iteration 4.22, T2).
 *
 * 订舱 10 个端点逐条钉住。`GET /bookings` 是本迭代新增的列表端点（T1 补口）。
 * 注意 `return` 是 JS 保留字，方法名用 `returned`，路径仍是 `/{id}/return`。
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
import { bookingService } from '@/services/booking/booking';

describe('bookingService', () => {
  it('list() GETs /bookings with status + orderId', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([{ id: 1, bookingNo: 'BK-1' }]);

    const rows = await bookingService.list('APPLYING', 11);

    expect(request.get).toHaveBeenCalledWith('/bookings', {
      params: { status: 'APPLYING', orderId: 11 },
    });
    expect(rows[0].bookingNo).toBe('BK-1');
  });

  it('list() drops blank status and undefined orderId', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([]);

    await bookingService.list('', undefined);

    expect(request.get).toHaveBeenCalledWith('/bookings', { params: {} });
  });

  it('export() GETs /bookings/export as blob with filters + format', async () => {
    const blob = new Blob(['pdf'], { type: 'application/pdf' });
    vi.mocked(request.get).mockResolvedValueOnce(blob);

    const out = await bookingService.export('pdf', { status: 'BOOKED', orderId: 11 });

    expect(request.get).toHaveBeenCalledWith('/bookings/export', {
      params: { status: 'BOOKED', orderId: 11, format: 'pdf' },
      responseType: 'blob',
    });
    expect(out).toBe(blob);
  });

  it('export() drops blank status and undefined orderId', async () => {
    vi.mocked(request.get).mockResolvedValueOnce(new Blob([]));

    await bookingService.export('xlsx', { status: '' });

    expect(request.get).toHaveBeenCalledWith('/bookings/export', {
      params: { format: 'xlsx' },
      responseType: 'blob',
    });
  });

  it('get() GETs /bookings/{id}', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ id: 3 });

    await bookingService.get(3);

    expect(request.get).toHaveBeenCalledWith('/bookings/3');
  });

  it('create() POSTs the payload', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 9, bookingNo: 'BK-9' });
    const body = { orderId: 11, carrierId: 21, vesselName: 'EVER GIVEN', cargo: [] };

    const created = await bookingService.create(body);

    expect(request.post).toHaveBeenCalledWith('/bookings', body);
    expect(created.bookingNo).toBe('BK-9');
  });

  it('submit() POSTs to /{id}/submit', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3, bookingStatus: 'APPLYING' });

    const v = await bookingService.submit(3);

    expect(request.post).toHaveBeenCalledWith('/bookings/3/submit');
    expect(v.bookingStatus).toBe('APPLYING');
  });

  it('acknowledge() POSTs {confirmNo} to /{id}/acknowledge', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3, bookingStatus: 'BOOKED' });

    await bookingService.acknowledge(3, 'SO-123');

    expect(request.post).toHaveBeenCalledWith('/bookings/3/acknowledge', { confirmNo: 'SO-123' });
  });

  it('confirm() POSTs to /{id}/confirm', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3 });

    await bookingService.confirm(3);

    expect(request.post).toHaveBeenCalledWith('/bookings/3/confirm');
  });

  it('allocate() POSTs {allocatedSpace} to /{id}/allocate', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3, allocatedSpace: '40HC x2' });

    await bookingService.allocate(3, '40HC x2');

    expect(request.post).toHaveBeenCalledWith('/bookings/3/allocate', { allocatedSpace: '40HC x2' });
  });

  it('returned() POSTs {reason} to /{id}/return', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3, bookingStatus: 'RETURNED' });

    await bookingService.returned(3, '客户取消出货');

    expect(request.post).toHaveBeenCalledWith('/bookings/3/return', { reason: '客户取消出货' });
  });

  it('amend() POSTs {reason} to /{id}/amend', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3 });

    await bookingService.amend(3, '改船期');

    expect(request.post).toHaveBeenCalledWith('/bookings/3/amend', { reason: '改船期' });
  });

  it('cancel() POSTs {reason} to /{id}/cancel', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3 });

    await bookingService.cancel(3, '重复订舱');

    expect(request.post).toHaveBeenCalledWith('/bookings/3/cancel', { reason: '重复订舱' });
  });
});
